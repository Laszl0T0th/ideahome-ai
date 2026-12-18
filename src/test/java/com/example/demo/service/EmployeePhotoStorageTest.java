package com.example.demo.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.transaction.support.TransactionSynchronization.*;

class EmployeePhotoStorageTest {
    @TempDir Path root;
    EmployeePhotoStorage photos;

    @BeforeEach
    void setup() {
        photos = new EmployeePhotoStorage(root);
    }

    private byte[] image(String format, int width, int height) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var pixels = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY);
        assertThat(ImageIO.write(pixels, format, bytes)).isTrue();
        return bytes.toByteArray();
    }

    private MockMultipartFile upload(byte[] bytes) {
        return new MockMultipartFile("image", "client-name.png", "image/png", bytes);
    }

    private String commitImage(byte[] bytes) throws IOException {
        var photo = photos.prepare(upload(bytes));
        TransactionSynchronizationManager.initSynchronization();
        try {
            String ref = photos.save(7, photo);
            complete(STATUS_COMMITTED);
            return ref;
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private void complete(int status) {
        for (TransactionSynchronization callback : TransactionSynchronizationManager.getSynchronizations()) {
            callback.afterCompletion(status);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"png", "jpeg", "gif", "bmp"})
    void keepsOnlyNormalizedPixelsAndBoundsOutput(String format) throws Exception {
        String ref = commitImage(image(format, 2048, 20));
        assertThat(ref).startsWith("/employee-photos/7-").endsWith(".png").doesNotContain("client-name");
        byte[] result = photos.read(7, ref);
        assertThat(result).startsWith(new byte[]{(byte) 137, 80, 78, 71});
        var image = ImageIO.read(new ByteArrayInputStream(result));
        assertThat(image.getWidth()).isEqualTo(1024);
        assertThat(image.getHeight()).isEqualTo(10);
    }

    @Test
    void rejectsInvalidAndOversizedImagesWithoutWriting() throws Exception {
        int max = 5 * 1024 * 1024;
        byte[] valid = image("png", 4, 4);
        assertThat(photos.prepare(upload(Arrays.copyOf(valid, max)))).isNotNull();
        for (byte[] data : new byte[][]{new byte[0], Arrays.copyOf(valid, 16), Arrays.copyOf(valid, max + 1),
                image("png", 8193, 1), image("png", 4000, 4001)}) {
            assertThatIOException().isThrownBy(() -> photos.prepare(upload(data)));
        }
        assertThat(root).isEmptyDirectory();
    }

    @Test
    void legacyLookupRejectsNonImagesAndNonLocalNames() throws Exception {
        Path images = Files.createDirectories(root.resolve("images"));
        Files.writeString(images.resolve("bad.png"), "not a picture");
        Files.write(root.resolve("other.png"), image("png", 2, 2));
        for (String ref : new String[]{null, "/images/bad.png", "/images/../other.png",
                "/images/..\\other.png", "/other.png", "/images/missing.png"}) {
            assertThatIOException().isThrownBy(() -> photos.read(7, ref));
        }
    }

    @Test
    void ownershipAndTransactionOutcomeControlRemoval() throws Exception {
        String ref = commitImage(image("png", 8, 8));
        Path file = root.resolve(ref.substring(1));
        assertThatIOException().isThrownBy(() -> photos.read(8, ref));
        photos.retire(8, ref);
        assertThat(file).exists();
        for (int status : new int[]{STATUS_ROLLED_BACK, STATUS_UNKNOWN, STATUS_COMMITTED}) {
            TransactionSynchronizationManager.initSynchronization();
            try {
                photos.retire(7, ref);
                assertThat(file).exists();
                complete(status);
                assertThat(Files.exists(file)).isEqualTo(status != STATUS_COMMITTED);
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }
    }

    @Test
    void failedCleanupIsRetriedWithoutScanningOtherFiles() throws Exception {
        String ref = commitImage(image("png", 8, 8));
        Path file = root.resolve(ref.substring(1));
        Path saved = Files.move(file, root.resolve("backup.png"));
        // A nonempty directory temporarily blocks deletion at this test-only path.
        Path blocker = Files.createDirectory(file).resolve("blocker");
        Files.createFile(blocker);
        TransactionSynchronizationManager.initSynchronization();
        try {
            photos.retire(7, ref);
            complete(STATUS_COMMITTED);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        Files.delete(blocker);
        Files.delete(file);
        Files.move(saved, file);
        Path unrelated = Files.createFile(file.resolveSibling("other.png"));
        photos.retryCleanup();
        assertThat(file).doesNotExist();
        assertThat(unrelated).exists();
    }
}
