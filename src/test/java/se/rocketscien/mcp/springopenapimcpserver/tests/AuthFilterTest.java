package se.rocketscien.mcp.springopenapimcpserver.tests;

import org.junit.jupiter.api.Test;

import se.rocketscien.mcp.springopenapimcpserver.BaseApplicationTest;

import static org.assertj.core.api.Assertions.assertThat;

class AuthFilterTest extends BaseApplicationTest {

    @Test
    void requestWithoutTokenIsUnauthorized() throws Exception {
        var response = post(null, "{}");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        assertThat(response.body()).contains("unauthorized");
    }

    @Test
    void requestWithUnknownTokenIsUnauthorized() throws Exception {
        assertThat(post("no-such-token", "{}").statusCode()).isEqualTo(401);
    }
}
