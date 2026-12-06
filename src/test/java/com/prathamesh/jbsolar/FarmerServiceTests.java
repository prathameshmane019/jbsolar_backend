package com.prathamesh.jbsolar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.prathamesh.jbsolar.api.ApiException;
import com.prathamesh.jbsolar.api.dto.FarmerRequest;
import com.prathamesh.jbsolar.domain.Farmer;
import com.prathamesh.jbsolar.domain.UserRole;
import com.prathamesh.jbsolar.repository.FarmerRepository;
import com.prathamesh.jbsolar.repository.PolicyRepository;
import com.prathamesh.jbsolar.repository.VendorAgentRepository;
import com.prathamesh.jbsolar.security.UserPrincipal;
import com.prathamesh.jbsolar.service.FarmerService;

class FarmerServiceTests {
    private static final String HASH_KEY = "test-identity-hash-key-with-at-least-32-bytes";

    @Test
    void reusesExistingFarmerWhenCreatingAnotherPolicyWithSameDetails() {
        FarmerRepository farmers = mock(FarmerRepository.class);
        Farmer existing = existingFarmer();
        when(farmers.findByAadhaarHash(org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(Optional.of(existing));

        FarmerService service = new FarmerService(farmers, mock(VendorAgentRepository.class),
                mock(PolicyRepository.class), HASH_KEY);
        FarmerRequest request = sameDetailsRequest();

        var response = service.create(request, admin());

        assertEquals(existing.getId(), response.id());
        assertEquals(existing.getCustomerCode(), response.customerCode());
        verify(farmers, never()).save(org.mockito.ArgumentMatchers.any(Farmer.class));
    }

    @Test
    void stillRejectsSameAadhaarWithDifferentFarmerDetails() {
        FarmerRepository farmers = mock(FarmerRepository.class);
        when(farmers.findByAadhaarHash(org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(Optional.of(existingFarmer()));

        FarmerService service = new FarmerService(farmers, mock(VendorAgentRepository.class),
                mock(PolicyRepository.class), HASH_KEY);
        FarmerRequest request = new FarmerRequest("Different Name", "9000000000", "234567890123",
                "Address", "District", "Taluka", "Village");

        ApiException exception = assertThrows(ApiException.class, () -> service.create(request, admin()));

        assertEquals("aadhaar_already_registered", exception.getCode());
        verify(farmers, never()).save(org.mockito.ArgumentMatchers.any(Farmer.class));
    }

    private Farmer existingFarmer() {
        Farmer farmer = new Farmer();
        farmer.setId(UUID.randomUUID());
        farmer.setCustomerCode("FM-2026-000001");
        farmer.setFullName("Farmer Name");
        farmer.setMobile("9000000000");
        farmer.setAddress("Address");
        farmer.setDistrict("District");
        farmer.setTaluka("Taluka");
        farmer.setVillage("Village");
        farmer.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return farmer;
    }

    private FarmerRequest sameDetailsRequest() {
        return new FarmerRequest("Farmer Name", "9000000000", "234567890123",
                "Address", "District", "Taluka", "Village");
    }

    private UserPrincipal admin() {
        return new UserPrincipal(UUID.randomUUID(), null, null, "9000000000", UserRole.ADMIN);
    }
}
