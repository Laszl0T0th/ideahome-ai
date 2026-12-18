package com.example.demo.controllers;

import com.example.demo.models.EmployeeModel;
import com.example.demo.models.EmployeeModelCreate;
import com.example.demo.service.EmployeePhotoStorage;
import com.example.demo.service.EmployeePhotoStorage.PreparedPhoto;
import com.example.demo.service.EmployeeService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

@Controller
@RequestMapping("/employee")
@RequiredArgsConstructor
@Slf4j
public class EmployeeController {
    private final EmployeeService employeeService;
    private final EmployeePhotoStorage photos;

    @InitBinder("employee")
    void bindEmployee(WebDataBinder binder) {
        binder.setAllowedFields("ID", "firstName", "lastName", "address");
    }

    @GetMapping({"", "/"})
    public CompletableFuture<String> getEmployee(Model model) {
        return employeeService.getEmployeesAsync().thenApply(employees -> {
            model.addAttribute("emps", employees);
            return "employees/index";
        });
    }

    @GetMapping("/{id}/photo")
    public CompletableFuture<ResponseEntity<byte[]>> photo(@PathVariable int id) {
        return employeeService.getEmployeeByIdAsync(id).thenApply(employee -> {
            if (employee == null) return ResponseEntity.notFound().build();
            try {
                byte[] image = photos.read(id, employee.getImageUrl());
                return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .contentType(MediaType.IMAGE_PNG).body(image);
            } catch (IOException unavailable) {
                return ResponseEntity.notFound().build();
            }
        });
    }

    @GetMapping("/create")
    public CompletableFuture<String> showCreateEmployeeForm(Model model) {
        model.addAttribute("employee", new EmployeeModelCreate());
        return CompletableFuture.completedFuture("employees/create");
    }

    @PostMapping("/create")
    public CompletableFuture<String> createEmployee(@RequestParam(value = "image", required = false) MultipartFile file,
            @Valid @ModelAttribute("employee") EmployeeModelCreate input, BindingResult errors) {
        PreparedPhoto photo = preparePhoto(file, errors);
        if (errors.hasErrors()) return CompletableFuture.completedFuture("employees/create");

        return employeeService.createEmployeeAsync(input, photo)
                .thenApply(message -> "redirect:/employee")
                .exceptionally(failure -> {
                    logFailure("create", failure);
                    errors.reject("employee.save", "Could not save the employee. Please try again.");
                    return "employees/create";
                });
    }

    @GetMapping("/edit")
    public CompletableFuture<String> editEmployeeForm(@RequestParam int id, Model model) {
        return employeeService.getEmployeeByIdAsync(id).thenApply(employee -> {
            if (employee == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            model.addAttribute("employee", employee);
            return "employees/edit";
        });
    }

    @PostMapping("/edit")
    public CompletableFuture<String> updateEmployee(@RequestParam(value = "image", required = false) MultipartFile file,
            @Valid @ModelAttribute("employee") EmployeeModel input, BindingResult errors) {
        if (input.getID() <= 0 || errors.hasFieldErrors("ID")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        PreparedPhoto photo = preparePhoto(file, errors);
        if (errors.hasErrors()) return redisplayEdit(input);

        return employeeService.updateEmployeeAsync(input, photo)
                .thenApply(message -> "redirect:/employee")
                .exceptionallyCompose(failure -> {
                    if (failure instanceof EntityNotFoundException || failure.getCause() instanceof EntityNotFoundException) {
                        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                    }
                    logFailure("update", failure);
                    errors.reject("employee.update", "Could not save changes. Please try again.");
                    return redisplayEdit(input);
                });
    }

    private CompletableFuture<String> redisplayEdit(EmployeeModel input) {
        return employeeService.getEmployeeByIdAsync(input.getID()).thenApply(current -> {
            if (current == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            input.setImageUrl(current.getImageUrl());
            return "employees/edit";
        });
    }

    private PreparedPhoto preparePhoto(MultipartFile file, BindingResult errors) {
        if (errors.hasErrors()) return null;
        try {
            return photos.prepare(file);
        } catch (IOException invalid) {
            errors.reject("image.upload", "Choose a valid JPEG, PNG, GIF or BMP up to 5 MB and 16 megapixels (maximum side 8192 pixels).");
            return null;
        }
    }

    @PostMapping("/delete")
    public CompletableFuture<String> deleteEmployee(@RequestParam int id, RedirectAttributes redirect) {
        return employeeService.deleteEmployeeAsync(id).handle((ignored, failure) -> {
            if (failure != null) {
                logFailure("delete", failure);
                redirect.addFlashAttribute("deleteError", "Could not delete the employee. Refresh and try again.");
            }
            return "redirect:/employee";
        });
    }

    private void logFailure(String operation, Throwable failure) {
        Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
        log.warn("Employee {} failed ({})", operation, cause.getClass().getSimpleName());
    }
}
