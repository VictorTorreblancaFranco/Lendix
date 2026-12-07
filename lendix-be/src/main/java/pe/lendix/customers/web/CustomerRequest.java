package pe.lendix.customers.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CustomerRequest(
        @NotBlank @Size(min = 3, max = 160) String fullName,
        @NotBlank @Pattern(regexp = "\\d{8}") String dni,
        @NotBlank @Pattern(regexp = "\\d{9}") String phone,
        @Email String email,
        String address,
        @Size(max = 1000) String notes) {
}
