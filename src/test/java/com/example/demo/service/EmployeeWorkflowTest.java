package com.example.demo.service;

import com.example.demo.models.EmployeeModel;
import com.example.demo.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:employee_workflow;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.jpa.hibernate.ddl-auto=create-drop",
        "ecommerce.app.jwtSecret=test-only", "app.products.seed=false", "app.ai.enabled=false"
})
class EmployeeWorkflowTest {
    @TempDir static Path root;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("app.employee.upload-root", () -> root.toString());
    }

    @Autowired WebApplicationContext context;
    @Autowired EmployeeRepository employees;
    @Autowired JdbcTemplate jdbc;
    @Autowired EmployeeService service;
    @Autowired EmployeePhotoStorage photos;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        employees.deleteAll();
    }

    private ResultActions dispatch(RequestBuilder request) throws Exception {
        var result = mvc.perform(request).andExpect(request().asyncStarted()).andReturn();
        return mvc.perform(asyncDispatch(result));
    }

    private MockMultipartHttpServletRequestBuilder form(int id, String first, String last, String address) {
        var request = multipart(id == 0 ? "/employee/create" : "/employee/edit");
        if (id != 0) request.param("ID", String.valueOf(id));
        request.param("firstName", first).param("lastName", last).param("address", address)
                .with(user("editor")).with(csrf());
        return request;
    }

    private MockMultipartHttpServletRequestBuilder form(int id) {
        return form(id, "Sam", "Sample", "Vienna");
    }

    private MockMultipartFile jpeg() throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 6, BufferedImage.TYPE_INT_RGB), "jpeg", bytes);
        return new MockMultipartFile("image", "original.jpg", "image/jpeg", bytes.toByteArray());
    }

    private EmployeeModel createWithPhoto() throws Exception {
        dispatch(form(0).file(jpeg())).andExpect(redirectedUrl("/employee"));
        return employees.findAll().getFirst();
    }

    private Path path(EmployeeModel employee) {
        return root.resolve(employee.getImageUrl().substring(1));
    }

    private List<Path> files() throws IOException {
        try (var paths = Files.walk(root)) {
            return paths.filter(Files::isRegularFile).sorted().toList();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "ADMIN"})
    void deleteRequiresPostRoleAndCsrfAndRemovesOnlySelectedRecord(String role) throws Exception {
        var employee = createWithPhoto();
        int id = employee.getID();
        dispatch(form(0)).andExpect(redirectedUrl("/employee"));
        var actor = user("person").roles(role);
        dispatch(get("/employee").with(actor)).andExpect(status().isOk())
                .andExpect(content().string(containsString("action=\"/employee/delete\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("/employee/" + id + "/photo")));
        String url = "/employee/delete?id=" + id;
        mvc.perform(get(url).with(actor)).andExpect(status().isMethodNotAllowed());
        mvc.perform(head(url).with(actor)).andExpect(status().isMethodNotAllowed());
        mvc.perform(post(url).with(actor)).andExpect(status().isForbidden());
        mvc.perform(post(url).with(csrf()).with(user("other").roles("OTHER"))).andExpect(status().isForbidden());
        assertThat(employees.count()).isEqualTo(2);
        assertThat(path(employee)).exists();

        dispatch(post("/employee/delete").param("id", Integer.toString(id)).with(actor).with(csrf()))
                .andExpect(redirectedUrl("/employee")).andExpect(flash().attributeCount(0));
        assertThat(employees.count()).isOne();
        assertThat(employees.findById(id)).isEmpty();
        assertThat(path(employee)).doesNotExist();
        dispatch(get("/employee/{id}/photo", id).with(actor)).andExpect(status().isNotFound());
    }

    @Test
    void photoIsReencodedAndRequiresDirectoryAccess() throws Exception {
        var employee = createWithPhoto();
        int id = employee.getID();
        assertThat(employee.getImageUrl()).matches("/employee-photos/" + id + "-[a-f0-9-]{36}\\.png");
        assertThat(path(employee)).exists();
        String url = "/employee/" + id + "/photo";
        mvc.perform(get(url)).andExpect(status().is3xxRedirection());
        mvc.perform(get(url).with(user("other").roles("OTHER"))).andExpect(status().isForbidden());
        mvc.perform(get("/uploads" + employee.getImageUrl()).with(user("editor"))).andExpect(status().isForbidden());
        for (String role : List.of("USER", "ADMIN")) {
            dispatch(get(url).with(user("viewer").roles(role))).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("no-store")))
                    .andExpect(content().contentType("image/png"))
                    .andExpect(content().bytes(Files.readAllBytes(path(employee))));
        }
        assertThat(ImageIO.read(path(employee).toFile()).getWidth()).isEqualTo(8);
        dispatch(get("/employee/edit").param("id", String.valueOf(id)).with(user("editor")))
                .andExpect(content().string(containsString(url)));
    }

    @Test
    void ignoresClientImageReferencesAndRetainsCurrentPhotoWhenEditingText() throws Exception {
        dispatch(form(0).param("imageUrl", "/images/untrusted.png")).andExpect(redirectedUrl("/employee"));
        var employee = employees.findAll().getFirst();
        assertThat(employee.getImageUrl()).isNull();
        dispatch(form(employee.getID()).file(jpeg())).andExpect(redirectedUrl("/employee"));
        var saved = employees.findById(employee.getID()).orElseThrow();
        dispatch(form(saved.getID(), "New", "Name", "Brno").param("imageUrl", "/images/untrusted.png")
                .file(new MockMultipartFile("image", "", "application/octet-stream", new byte[0])))
                .andExpect(redirectedUrl("/employee"));
        var updated = employees.findById(saved.getID()).orElseThrow();
        assertThat(updated.getImageUrl()).isEqualTo(saved.getImageUrl());
        assertThat(updated.getAddress()).isEqualTo("Brno");
        assertThat(path(saved)).exists();
    }

    @Test
    void legacyFilesAreReadPrivatelyAndNeverDeleted() throws Exception {
        var file = Files.createDirectories(root.resolve("images")).resolve("old photo.jpg");
        byte[] original = jpeg().getBytes();
        Files.write(file, original);
        dispatch(form(0)).andExpect(redirectedUrl("/employee"));
        int id = employees.findAll().getFirst().getID();
        jdbc.update("update EMPLOYEE set image_url=? where ID=?", "/images/old photo.jpg", id);
        mvc.perform(get("/uploads/images/old photo.jpg")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/uploads/images/old photo.jpg").with(user("editor"))).andExpect(status().isForbidden());
        dispatch(get("/employee/{id}/photo", id).with(user("editor")))
                .andExpect(status().isOk()).andExpect(content().contentType("image/png"));
        dispatch(form(id).file(jpeg())).andExpect(redirectedUrl("/employee"));
        assertThat(file).hasBinaryContent(original);
        var managed = employees.findById(id).orElseThrow();
        dispatch(form(id).file(jpeg())).andExpect(redirectedUrl("/employee"));
        assertThat(path(managed)).doesNotExist();
        assertThat(path(employees.findById(id).orElseThrow())).exists();
        dispatch(form(0)).andExpect(redirectedUrl("/employee"));
        int legacyId = employees.findAll().stream().filter(e -> e.getID() != id).findFirst().orElseThrow().getID();
        jdbc.update("update EMPLOYEE set image_url=? where ID=?", "/images/old photo.jpg", legacyId);
        dispatch(post("/employee/delete").param("id", String.valueOf(legacyId)).with(user("editor")).with(csrf()))
                .andExpect(redirectedUrl("/employee"));
        assertThat(file).hasBinaryContent(original);
    }

    @Test
    void invalidPhotoIsRejectedBeforeEitherWrite() throws Exception {
        var employee = createWithPhoto();
        var before = files();
        var invalid = new MockMultipartFile("image", "photo.png", "image/png", new byte[]{1, 2, 3});
        for (int id : List.of(0, employee.getID())) {
            dispatch(form(id, "Changed", "Name", "Test").file(invalid)).andExpect(status().isOk())
                    .andExpect(content().string(containsString("Choose a valid JPEG")));
        }
        assertThat(employees.count()).isOne();
        assertThat(employees.findAll().getFirst()).isEqualTo(employee);
        assertThat(files()).isEqualTo(before);
    }

    @Test
    void validatesAllTextFieldsBeforePhotoWritesOnBothForms() throws Exception {
        String max = "x".repeat(255);
        dispatch(form(0, max, max, max).file(jpeg())).andExpect(redirectedUrl("/employee"));
        var employee = employees.findAll().getFirst();
        var before = files();
        for (int id : List.of(0, employee.getID())) {
            for (String invalid : List.of("   ", max + "x")) {
                for (var request : List.of(form(id, invalid, "Last", "Street"), form(id, "First", invalid, "Street"),
                        form(id, "First", "Last", invalid))) {
                    dispatch(request.file(jpeg())).andExpect(status().isOk())
                            .andExpect(model().attributeHasErrors("employee"))
                            .andExpect(content().string(containsString(invalid.isBlank() ? "is required" : "at most 255")));
                }
            }
        }
        assertThat(employees.count()).isOne();
        assertThat(employees.findAll().getFirst()).isEqualTo(employee);
        assertThat(files()).isEqualTo(before);
        dispatch(form(employee.getID(), max, max, max)).andExpect(redirectedUrl("/employee"));
    }

    @Test
    void rollbackAfterImageWritePreservesPreviousFileAndCleansNewFiles() throws Exception {
        var employee = createWithPhoto();
        var before = files();
        byte[] old = Files.readAllBytes(path(employee));
        // The initial identity insert succeeds. Only a flush with a photo fails.
        jdbc.execute("alter table EMPLOYEE add constraint reject_photo check (image_url is null or FirstName <> 'Reject')");
        try {
            for (int id : List.of(0, employee.getID())) {
                dispatch(form(id, "Reject", "Sample", "Test").file(jpeg())).andExpect(status().isOk())
                        .andExpect(content().string(containsString("Could not save")));
                assertThat(employees.count()).isOne();
                assertThat(employees.findAll().getFirst()).isEqualTo(employee);
                assertThat(files()).isEqualTo(before);
                assertThat(path(employee)).hasBinaryContent(old);
            }
        } finally {
            jdbc.execute("alter table EMPLOYEE drop constraint reject_photo");
        }
    }

    @Test
    void rejectedDeleteKeepsPhotoAndInformsUser() throws Exception {
        var employee = createWithPhoto();
        jdbc.execute("create table employee_ref (employee_id int references EMPLOYEE(ID))");
        try {
            jdbc.update("insert into employee_ref values (?)", employee.getID());
            var result = dispatch(post("/employee/delete").param("id", String.valueOf(employee.getID()))
                    .with(user("editor")).with(csrf())).andExpect(redirectedUrl("/employee"))
                    .andExpect(flash().attributeExists("deleteError")).andReturn();
            dispatch(get("/employee").flashAttrs(result.getFlashMap()).with(user("editor")))
                    .andExpect(content().string(containsString("Could not delete the employee")));
            assertThat(employees.findAll().getFirst()).isEqualTo(employee);
            assertThat(path(employee)).exists();
        } finally {
            jdbc.execute("drop table employee_ref");
        }
    }

    @Test
    void editingMissingRecordDoesNotWriteImage() throws Exception {
        var before = files();
        dispatch(form(9999).file(jpeg())).andExpect(status().isNotFound());
        assertThat(files()).isEqualTo(before);
    }

    @Test
    void overlappingReplacementsLeaveOnlyTheLastCommittedPhoto() throws Exception {
        var before = files();
        var employee = createWithPhoto();
        int id = employee.getID();
        var first = service.getEmployeeByIdAsync(id).join();
        var second = service.getEmployeeByIdAsync(id).join();
        var photo = photos.prepare(jpeg());
        CompletableFuture.allOf(service.updateEmployeeAsync(first, photo), service.updateEmployeeAsync(second, photo))
                .get(10, TimeUnit.SECONDS);
        var current = employees.findById(id).orElseThrow();
        assertThat(path(employee)).doesNotExist();
        assertThat(path(current)).exists();
        assertThat(files().stream().filter(p -> !before.contains(p))).containsExactly(path(current));
    }

    @Test
    void sharedReferencePreventsRemovalAndCannotBeServedAsAnotherEmployeesPhoto() throws Exception {
        var owner = createWithPhoto();
        dispatch(form(0)).andExpect(redirectedUrl("/employee"));
        int other = employees.findAll().stream().filter(e -> e.getID() != owner.getID()).findFirst().orElseThrow().getID();
        jdbc.update("update EMPLOYEE set image_url=? where ID=?", owner.getImageUrl(), other);
        dispatch(get("/employee/{id}/photo", other).with(user("editor"))).andExpect(status().isNotFound());
        dispatch(form(owner.getID()).file(jpeg())).andExpect(redirectedUrl("/employee"));
        assertThat(path(owner)).exists();
        assertThat(employees.findById(other).orElseThrow().getImageUrl()).isEqualTo(owner.getImageUrl());
    }
}
