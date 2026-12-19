package se.rocketscien.mcp.springopenapimcpserver.tests;

import org.junit.jupiter.api.Test;

import se.rocketscien.mcp.springopenapimcpserver.BaseApplicationTest;

import static org.assertj.core.api.Assertions.assertThat;

class CallToolTest extends BaseApplicationTest {

    @Test
    void pathParameterIsSubstitutedAndAuthorizationPassedThrough() {
        var response = callTool(TOKEN_A, "petstore_getPetById", "{\"petId\": 42}");

        assertThat(response).contains("tom");
        assertThat(DOWNSTREAM_CALLS.get("/pet/42"))
                .contains("GET")
                .contains("Bearer token-a")
                .contains("openapi-mcp");
    }

    @Test
    void queryParameterIsForwarded() {
        var response = callTool(TOKEN_A, "petstore_findPetsByStatus", "{\"status\": \"sold\"}");

        assertThat(response).contains("rex");
        assertThat(DOWNSTREAM_CALLS.get("/pet/findByStatus")).contains("status=sold");
    }

    @Test
    void requestBodyIsSentAsJson() {
        var response = callTool(TOKEN_A, "petstore_addPet", "{\"name\": \"rex\", \"tag\": \"dog\"}");

        assertThat(response).contains("created");
        assertThat(DOWNSTREAM_CALLS.get("/pet"))
                .contains("POST")
                .contains("\"name\":\"rex\"")
                .contains("\"tag\":\"dog\"");
    }

    @Test
    void downstreamErrorBecomesToolError() {
        var response = callTool(TOKEN_A, "petstore_getPetById", "{\"petId\": 999}");

        assertThat(response).contains("pet not found");
        assertThat(response).contains("\"isError\":true");
    }
}
