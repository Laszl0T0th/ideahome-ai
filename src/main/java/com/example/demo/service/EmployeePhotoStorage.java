package com.example.demo.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

@Component
@Slf4j
public class EmployeePhotoStorage {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_PIXELS = 16_000_000;
    private static final int MAX_SIDE = 8192;
    private static final int PREVIEW_SIDE = 1024;
    private static final String LEGACY = "/images/";
    private static final String MANAGED = "/employee-photos/";
    private static final Pattern NAME = Pattern.compile("[0-9]+-[a-f0-9-]{36}\\.png");
    private static final Set<String> FORMATS = Set.of("jpeg", "png", "bmp", "gif");
    private final Path legacy;
    private final Path managed;
    private final Set<Path> pendingDeletes = ConcurrentHashMap.newKeySet();

    public EmployeePhotoStorage(@Value("${app.employee.upload-root}") Path root) {
        legacy = root.resolve("images");
        managed = root.resolve("employee-photos");
    }

    public static final class PreparedPhoto {
        private final byte[] png;

        private PreparedPhoto(byte[] png) {
            this.png = png;
        }
    }

    public PreparedPhoto prepare(MultipartFile file) throws IOException {
        if (file == null || (file.isEmpty() && "".equals(file.getOriginalFilename()))) return null;
        if (file.isEmpty() || file.getSize() > MAX_BYTES) throw new IOException("Invalid image size");
        try (var stream = file.getInputStream()) {
            return new PreparedPhoto(normalize(stream));
        }
    }

    // Discard the original filename, metadata and any content outside the first frame.
    private byte[] normalize(InputStream stream) throws IOException {
        byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) throw new IOException("Image too large");
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Unknown image format");
            var reader = readers.next();
            try {
                if (!FORMATS.contains(reader.getFormatName().toLowerCase(Locale.ROOT))) {
                    throw new IOException("Unsupported image format");
                }
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || Math.max(width, height) > MAX_SIDE
                        || (long) width * height > MAX_PIXELS) {
                    throw new IOException("Invalid image dimensions");
                }
                var params = reader.getDefaultReadParam();
                int step = Math.ceilDiv(Math.max(width, height), PREVIEW_SIDE);
                params.setSourceSubsampling(step, step, 0, 0);
                reader.addIIOReadWarningListener((source, warning) -> {
                    throw new IllegalArgumentException("Damaged image");
                });
                BufferedImage image = reader.read(0, params);
                var png = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
                int[] row = new int[image.getWidth()];
                for (int y = 0; y < image.getHeight(); y++) {
                    image.getRGB(0, y, row.length, 1, row, 0, row.length);
                    png.setRGB(0, y, row.length, 1, row, 0, row.length);
                }
                var output = new ByteArrayOutputStream();
                if (!ImageIO.write(png, "png", output)) throw new IOException("PNG encoder unavailable");
                return output.toByteArray();
            } finally {
                reader.dispose();
            }
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid image", malformed);
        }
    }

    public byte[] read(int id, String reference) throws IOException {
        if (reference == null) throw new FileNotFoundException();
        if (reference.startsWith(LEGACY)) {
            String name = reference.substring(LEGACY.length());
            if (name.isBlank() || name.contains("/") || name.contains("\\") || name.contains(":")
                    || name.indexOf(0) >= 0 || Files.isSymbolicLink(legacy)) throw new FileNotFoundException();
            Path file = legacy.resolve(name);
            if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) throw new FileNotFoundException();
            try (var stream = Files.newInputStream(file, NOFOLLOW_LINKS)) {
                return normalize(stream);
            }
        }
        Path path = ownedPath(id, reference);
        if (path == null || !Files.isRegularFile(path, NOFOLLOW_LINKS)) throw new FileNotFoundException();
        try (var stream = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("Image too large");
            return bytes;
        }
    }

    private Path ownedPath(int id, String reference) {
        if (reference == null || !reference.startsWith(MANAGED + id + "-") || Files.isSymbolicLink(managed)) {
            return null;
        }
        String name = reference.substring(MANAGED.length());
        return NAME.matcher(name).matches() ? managed.resolve(name) : null;
    }

    String save(int id, PreparedPhoto photo) {
        String name = id + "-" + UUID.randomUUID() + ".png";
        Path path = managed.resolve(name);
        try {
            Files.createDirectories(managed);
            if (Files.isSymbolicLink(managed)) throw new IOException("Invalid photo directory");
            Files.createFile(path);
            try {
                deleteOnCompletion(path, TransactionSynchronization.STATUS_ROLLED_BACK);
                Files.write(path, photo.png, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
            } catch (IOException | RuntimeException failure) {
                remove(path);
                throw failure;
            }
            return MANAGED + name;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    void retire(int id, String reference) {
        Path path = ownedPath(id, reference);
        if (path != null) deleteOnCompletion(path, TransactionSynchronization.STATUS_COMMITTED);
    }

    private void deleteOnCompletion(Path path, int expectedStatus) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == expectedStatus) remove(path);
                if (status == STATUS_UNKNOWN) log.warn("Uncertain transaction outcome, kept {}", path.getFileName());
            }
        });
    }

    private void remove(Path path) {
        try {
            if (Files.isSymbolicLink(managed)) throw new IOException("Invalid photo directory");
            Files.deleteIfExists(path);
            pendingDeletes.remove(path);
        } catch (IOException | SecurityException failure) {
            pendingDeletes.add(path);
            log.warn("Photo cleanup pending for {} ({})", path.getFileName(), failure.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelay = 60000)
    void retryCleanup() {
        pendingDeletes.forEach(this::remove);
    }
}
