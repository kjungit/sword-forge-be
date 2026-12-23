package com.swordforge;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 요청 제한 (2026-12-11): past the burst a client gets 429 in the API envelope; health checks are free. */
@SpringBootTest(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.requests-per-second=0.001",
        "app.rate-limit.burst=3"
})
@AutoConfigureMockMvc
class RateLimitTests {

    @Autowired private MockMvc mockMvc;

    @Test
    void theFourthQuickRequestIsRefused() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(get("/api/v1/weapons")).andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/v1/weapons"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("too many requests"));
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/v1/health")).andExpect(status().isOk());
        }
    }
}
