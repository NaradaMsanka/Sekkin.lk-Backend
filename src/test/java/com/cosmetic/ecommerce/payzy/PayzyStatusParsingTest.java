package com.cosmetic.ecommerce.payzy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;

class PayzyStatusParsingTest {
    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode json(String text) throws Exception { return mapper.readTree(text); }

    @Test void parsesEveryAttemptAndOnlyTheLiteralTrueStringIsPaid() throws Exception {
        var records = PayzyGatewayClient.parseStatus(json("""
                [{"paid_status":"False"},
                 {"paid_status":"True","payzyOrderNumber":"PZY-1","orderAmount":"14000.00","createdAt":"2026-12-13T10:30:00Z"},
                 {"paid_status":"False"}]
                """));
        assertEquals(3, records.size());
        assertFalse(records.get(0).paid());
        assertTrue(records.get(1).paid());
        assertEquals("PZY-1", records.get(1).providerReference());
        assertEquals(new BigDecimal("14000.00"), records.get(1).reportedAmount());
        assertFalse(records.get(2).paid());
        assertTrue(PayzyGatewayClient.parseStatus(json("[]")).isEmpty());
        assertTrue(PayzyGatewayClient.parseStatus(json("{\"message\":\"Order not found\"}")).isEmpty());
    }

    @Test void parsesTheFiveAttemptsInTheSuppliedPayzyPdf() throws Exception {
        var records = PayzyGatewayClient.parseStatus(json("""
                [
                  {"paid_status":"False","payzyOrderNumber":"1740-024232-3141","orderAmount":"31695.14","createdAt":"2025-02-20T05:00:33.000Z"},
                  {"paid_status":"False","payzyOrderNumber":"1740-024232-7851","orderAmount":"31695.14","createdAt":"2025-02-20T05:00:41.000Z"},
                  {"paid_status":"False","payzyOrderNumber":"1740-024232-9631","orderAmount":"31695.14","createdAt":"2025-02-20T05:01:14.000Z"},
                  {"paid_status":"False","payzyOrderNumber":"1740-024232-5241","orderAmount":"31695.14","createdAt":"2025-02-20T05:01:26.000Z"},
                  {"paid_status":"True","payzyOrderNumber":"1740-024232-6751","orderAmount":"31695.14","createdAt":"2025-02-20T05:02:52.000Z"}
                ]
                """));
        assertEquals(5, records.size());
        assertTrue(records.subList(0, 4).stream().noneMatch(PayzyGatewayClient.StatusRecord::paid));
        var success = records.get(4);
        assertTrue(success.paid());
        assertEquals("1740-024232-6751", success.providerReference());
        assertEquals(new BigDecimal("31695.14"), success.reportedAmount());
        assertEquals(OffsetDateTime.parse("2025-02-20T05:02:52.000Z"), success.providerCreatedAt());
    }

    @Test void rejectsMalformedUnknownOrIncompleteSuccessEvidence() throws Exception {
        for (String raw : new String[] {
                "{}", "null", "[{\"paid_status\":true}]", "[{\"paid_status\":\"true\"}]",
                "[{\"paid_status\":\"True\",\"orderAmount\":\"14000.00\"}]",
                "[{\"paid_status\":\"True\",\"payzyOrderNumber\":\"PZY-1\",\"orderAmount\":\"NaN\"}]",
                "[{\"paid_status\":\"True\",\"payzyOrderNumber\":\"PZY-1\",\"orderAmount\":\"14000.001\"}]"
        }) assertThrows(PayzyGatewayClient.GatewayException.class,
                () -> PayzyGatewayClient.parseStatus(json(raw)), raw);
        assertThrows(Exception.class, () -> json("[{"));
    }
}
