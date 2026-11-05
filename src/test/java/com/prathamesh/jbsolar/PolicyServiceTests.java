package com.prathamesh.jbsolar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.prathamesh.jbsolar.api.dto.PolicyRequest;
import com.prathamesh.jbsolar.domain.Farmer;
import com.prathamesh.jbsolar.domain.Policy;
import com.prathamesh.jbsolar.domain.PolicyPlan;
import com.prathamesh.jbsolar.domain.RecordStatus;
import com.prathamesh.jbsolar.domain.UserRole;
import com.prathamesh.jbsolar.domain.Vendor;
import com.prathamesh.jbsolar.domain.VendorAgent;
import com.prathamesh.jbsolar.repository.FarmerRepository;
import com.prathamesh.jbsolar.repository.PolicyPlanRepository;
import com.prathamesh.jbsolar.repository.PolicyRepository;
import com.prathamesh.jbsolar.repository.VendorAgentRepository;
import com.prathamesh.jbsolar.repository.VendorRepository;
import com.prathamesh.jbsolar.security.UserPrincipal;
import com.prathamesh.jbsolar.service.MobileFileService;
import com.prathamesh.jbsolar.service.PolicyService;

class PolicyServiceTests {

    @Test
    void agentCanCreatePolicyForFarmerCreatedUnderAnotherVendor() {
        UUID farmerId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        UUID agentVendorId = UUID.randomUUID();
        UUID farmerVendorId = UUID.randomUUID();

        FarmerRepository farmers = mock(FarmerRepository.class);
        PolicyRepository policies = mock(PolicyRepository.class);
        PolicyPlanRepository plans = mock(PolicyPlanRepository.class);
        VendorRepository vendors = mock(VendorRepository.class);
        VendorAgentRepository agents = mock(VendorAgentRepository.class);

        Vendor farmerVendor = new Vendor();
        farmerVendor.setId(farmerVendorId);
        VendorAgent farmerCreator = new VendorAgent();
        farmerCreator.setVendor(farmerVendor);
        Farmer farmer = new Farmer();
        farmer.setId(farmerId);
        farmer.setFullName("Farmer");
        farmer.setCustomerCode("F-123");
        farmer.setCreatedBy(farmerCreator);
        when(farmers.findById(farmerId)).thenReturn(Optional.of(farmer));

        PolicyPlan plan = new PolicyPlan();
        plan.setId(planId);
        plan.setName("Plan");
        plan.setDurationMonths(12);
        plan.setPrice(new BigDecimal("100.00"));
        plan.setGstPercentage(new BigDecimal("18.00"));
        plan.setStatus(RecordStatus.ACTIVE);
        when(plans.findById(planId)).thenReturn(Optional.of(plan));

        Vendor agentVendor = new Vendor();
        agentVendor.setId(agentVendorId);
        agentVendor.setName("Agent vendor");
        agentVendor.setStatus(RecordStatus.ACTIVE);
        when(vendors.findById(agentVendorId)).thenReturn(Optional.of(agentVendor));

        VendorAgent agent = new VendorAgent();
        agent.setVendor(agentVendor);
        agent.setStatus(RecordStatus.ACTIVE);
        when(agents.findById(agentId)).thenReturn(Optional.of(agent));
        when(policies.save(any(Policy.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PolicyService service = new PolicyService(policies, farmers, plans, vendors, agents,
                mock(MobileFileService.class));
        PolicyRequest request = new PolicyRequest(farmerId, planId, LocalDate.of(2026, 1, 1),
                agentVendorId, agentId, null, null);
        UserPrincipal principal = new UserPrincipal(UUID.randomUUID(), agentId, agentVendorId,
                "+919000000000", UserRole.VENDOR_AGENT);

        var response = service.create(request, principal);

        assertEquals(farmerId, response.farmerId());
        assertEquals(agentVendorId, response.vendorId());
        verify(farmers).findById(farmerId);
        verify(farmers, never()).findByIdAndCreatedByVendorId(farmerId, agentVendorId);
    }
}
