package se.rocketscien.mcp.springopenapimcpserver.tests;

import org.junit.jupiter.api.Test;

import se.rocketscien.mcp.springopenapimcpserver.BaseApplicationTest;

import static org.assertj.core.api.Assertions.assertThat;

class ToolVisibilityTest extends BaseApplicationTest {

    @Test
    void tokenSeesAllToolsOfItsServers() {
        var tools = listTools(TOKEN_A);

        assertThat(tools).contains("petstore_findPetsByStatus");
        assertThat(tools).contains("petstore_getPetById");
        assertThat(tools).contains("petstore_addPet");
    }

    @Test
    void tokenSeesOnlyToolsMatchingTheServerFilters() {
        var tools = listTools(TOKEN_B);

        assertThat(tools).contains("petstore-status_findPetsByStatus");
        assertThat(tools).doesNotContain("petstore-status_getPetById");
        assertThat(tools).doesNotContain("petstore_getPetById");
    }

    @Test
    void hiddenToolIsUnknown() {
        var response = callTool(TOKEN_B, "petstore_getPetById", "{\"petId\": 42}");

        assertThat(response).contains("Unknown tool");
    }

    @Test
    void inputSchemaCarriesParametersAndResolvedBody() {
        var tools = listTools(TOKEN_A);

        assertThat(tools).contains("\"petId\"");
        assertThat(tools).contains("\"status\"");
        assertThat(tools).contains("\"tag\"");
        assertThat(tools).contains("recursive reference");
    }
}
