package com.swordforge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 출시 전 로그인 (2026-12-11): guest accounts, bearer tokens, refresh rotation; CSRF and Basic Auth stay. */
@SpringBootTest(properties = {
        "app.security.enabled=true",
        "spring.security.user.name=admin",
        "spring.security.user.password=password",
        "spring.security.user.roles=ADMIN"
})
@AutoConfigureMockMvc
class AuthTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    private JsonNode post200(String path, String body) throws Exception {
        String json = mockMvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).path("data");
    }

    @Test
    void guestTokenOpensOnlyItsOwnSave() throws Exception {
        JsonNode tokens = post200("/api/v1/auth/guest", "{\"deviceId\":\"device-1\"}");
        String userId = tokens.path("userId").asText();
        String access = tokens.path("accessToken").asText();
        Assertions.assertTrue(userId.startsWith("g_"));
        Assertions.assertEquals(3600, tokens.path("accessExpiresIn").asLong());

        mockMvc.perform(get("/api/v1/saves/" + userId).header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentWeaponId").value("jade_normal_01"));
        // another player's save is forbidden; no token is 401; a broken token is 401 in the envelope
        mockMvc.perform(get("/api/v1/saves/someone-else").header("Authorization", "Bearer " + access))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/saves/" + userId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/saves/" + userId).header("Authorization", "Bearer " + access + "x"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
        // CSRF still applies to a bearer request
        mockMvc.perform(post("/api/v1/idle/claim").header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":\"" + userId + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/idle/claim").with(csrf()).header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":\"" + userId + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void refreshRotatesAndLogoutEndsTheToken() throws Exception {
        JsonNode first = post200("/api/v1/auth/guest", "{}");
        String refresh = first.path("refreshToken").asText();
        JsonNode second = post200("/api/v1/auth/refresh", "{\"refreshToken\":\"" + refresh + "\"}");
        Assertions.assertEquals(first.path("userId").asText(), second.path("userId").asText());
        // the old refresh token is used up
        mockMvc.perform(post("/api/v1/auth/refresh").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refresh + "\"}"))
                .andExpect(status().isBadRequest());
        String next = second.path("refreshToken").asText();
        post200("/api/v1/auth/logout", "{\"refreshToken\":\"" + next + "\"}");
        mockMvc.perform(post("/api/v1/auth/refresh").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + next + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/link/google").with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("google sign-in is not configured yet"));
    }

    @Test
    void basicAuthStillWorksForTheAdmin() throws Exception {
        mockMvc.perform(get("/api/v1/saves/anyone").header("Authorization",
                        "Basic " + java.util.Base64.getEncoder().encodeToString("admin:password".getBytes())))
                .andExpect(status().isOk());
    }
}
