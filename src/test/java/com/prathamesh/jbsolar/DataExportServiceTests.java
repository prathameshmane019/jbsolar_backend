package com.prathamesh.jbsolar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import com.prathamesh.jbsolar.api.dto.DataQuery;
import com.prathamesh.jbsolar.domain.Farmer;
import com.prathamesh.jbsolar.domain.Invoice;
import com.prathamesh.jbsolar.domain.Payment;
import com.prathamesh.jbsolar.domain.Policy;
import com.prathamesh.jbsolar.domain.PolicyPlan;
import com.prathamesh.jbsolar.domain.Vendor;
import com.prathamesh.jbsolar.domain.VendorAgent;
import com.prathamesh.jbsolar.repository.FarmerRepository;
import com.prathamesh.jbsolar.repository.InvoiceRepository;
import com.prathamesh.jbsolar.repository.PolicyPlanRepository;
import com.prathamesh.jbsolar.repository.PolicyRepository;
import com.prathamesh.jbsolar.repository.VendorAgentRepository;
import com.prathamesh.jbsolar.repository.VendorRepository;
import com.prathamesh.jbsolar.service.DataExportService;

class DataExportServiceTests {

    @Test
    void exportsInvoicesAsDownloadableWorksheet() throws Exception {
        InvoiceRepository invoices = mock(InvoiceRepository.class);
        Invoice invoice = sampleInvoice();
        Pageable pageable = PageRequest.of(0, 100);
        DataExportService service = service(invoices);
        when(invoices.findAll(org.mockito.ArgumentMatchers.<Specification<Invoice>>any(),
                any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(invoice), pageable, 1));

        byte[] export = service.export("invoices", query());

        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(export))) {
            var sheet = workbook.getSheet("Invoices");
            assertNotNull(sheet);
            assertEquals("Invoice number", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("INV-2026-000001", sheet.getRow(1).getCell(0).getStringCellValue());
            assertEquals("PLC-2026-000001", sheet.getRow(1).getCell(3).getStringCellValue());
            assertEquals("VND-0001", sheet.getRow(1).getCell(11).getStringCellValue());
        }
    }

    @Test
    void includesInvoicesInAllDataExport() throws Exception {
        DataExportService service = service(mock(InvoiceRepository.class));

        byte[] export = service.export("all", query());

        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(export))) {
            assertNotNull(workbook.getSheet("Invoices"));
        }
    }

    private DataExportService service(InvoiceRepository invoices) {
        VendorRepository vendors = mock(VendorRepository.class);
        VendorAgentRepository agents = mock(VendorAgentRepository.class);
        FarmerRepository farmers = mock(FarmerRepository.class);
        PolicyPlanRepository plans = mock(PolicyPlanRepository.class);
        PolicyRepository policies = mock(PolicyRepository.class);

        when(vendors.findAll(org.mockito.ArgumentMatchers.<Specification<Vendor>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());
        when(agents.findAll(org.mockito.ArgumentMatchers.<Specification<VendorAgent>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());
        when(farmers.findAll(org.mockito.ArgumentMatchers.<Specification<Farmer>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());
        when(plans.findAll(org.mockito.ArgumentMatchers.<Specification<PolicyPlan>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());
        when(policies.findAll(org.mockito.ArgumentMatchers.<Specification<Policy>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());
        when(invoices.findAll(org.mockito.ArgumentMatchers.<Specification<Invoice>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());

        return new DataExportService(vendors, agents, farmers, plans, policies, invoices);
    }

    private DataQuery query() {
        return new DataQuery(0, 100, null, null, null, null, null, null, null);
    }

    private Invoice sampleInvoice() {
        Farmer farmer = new Farmer();
        farmer.setCustomerCode("FM-2026-000001");
        farmer.setFullName("Sample Farmer");
        farmer.setMobile("9000000000");

        Vendor vendor = new Vendor();
        vendor.setVendorCode("VND-0001");
        vendor.setName("Sample Vendor");

        PolicyPlan plan = new PolicyPlan();
        plan.setPlanCode("PLN-0001");
        plan.setName("Sample Plan");

        Policy policy = new Policy();
        policy.setPolicyNumber("PLC-2026-000001");
        policy.setStartDate(LocalDate.of(2026, 1, 1));
        policy.setEndDate(LocalDate.of(2027, 1, 1));
        policy.setFarmer(farmer);
        policy.setVendor(vendor);
        policy.setPlan(plan);

        Payment payment = new Payment();
        payment.setPaymentNumber("PAY-2026-000001");
        payment.setGateway("DUMMY");
        payment.setPaymentMethod("DUMMY");
        payment.setPaidAt(Instant.parse("2026-01-01T00:00:00Z"));

        Invoice invoice = new Invoice();
        invoice.setInvoiceNumber("INV-2026-000001");
        invoice.setInvoiceDate(LocalDate.of(2026, 1, 1));
        invoice.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        invoice.setAmount(new BigDecimal("100.00"));
        invoice.setGstAmount(new BigDecimal("18.00"));
        invoice.setTotalAmount(new BigDecimal("118.00"));
        invoice.setPolicy(policy);
        invoice.setPayment(payment);
        return invoice;
    }
}
