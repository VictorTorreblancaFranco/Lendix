package pe.lendix.customers.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CustomerRequest(
        @NotBlank @Size(min = 3, max = 160) String fullName,
        @NotBlank @Pattern(regexp = "\\d{8}") String dni,
        @NotBlank @Pattern(regexp = "9\\d{8}") String phone,
        @Email String email,
        @NotBlank @Size(min = 5, max = 500) String address,
        @NotBlank @Size(min = 3, max = 240) String addressReference,
        String district, String street, String lot, String houseNumber,
        Boolean phoneIsYape, Boolean phoneIsPlin, String alternatePhone, String alternateWallet,
        @Size(max = 1000) String notes,
        String yapePhone, String plinPhone, String bankName, String accountType,
        String accountNumber, String cci) {
}
