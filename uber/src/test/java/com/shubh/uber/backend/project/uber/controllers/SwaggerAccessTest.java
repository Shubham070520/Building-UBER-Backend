package com.shubh.uber.backend.project.uber.controllers;

import com.shubh.uber.backend.project.uber.TestContainerConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.reactive.server.WebTestClient;

@AutoConfigureWebTestClient(timeout = "100000")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainerConfiguration.class)
class SwaggerAccessTest {

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void apiDocs_arePublic() {
        webTestClient.get().uri("/v3/api-docs").exchange().expectStatus().isOk();
    }

    @Test
    void swaggerUi_isPublic() {
        webTestClient.get().uri("/swagger-ui/index.html").exchange().expectStatus().isOk();
    }

    @Test
    void riderEndpoints_stillNeedAToken() {
        webTestClient.get().uri("/riders/getMyProfile").exchange().expectStatus().is4xxClientError();
    }
}
