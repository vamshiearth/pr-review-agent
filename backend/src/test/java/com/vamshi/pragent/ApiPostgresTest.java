package com.vamshi.pragent;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

/** The same checks on PostgreSQL, with the schema from the Flyway migrations, as in production. */
@SpringBootTest(properties = {
    "spring.datasource.url=${PRAGENT_TEST_DATABASE_URL}",
    "spring.datasource.username=${PRAGENT_TEST_DATABASE_USERNAME}",
    "spring.datasource.password=${PRAGENT_TEST_DATABASE_PASSWORD}",
    "spring.datasource.driver-class-name=org.postgresql.Driver",
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=validate",
    "pragent.recovery.initial-delay-ms=86400000"
})
@EnabledIfEnvironmentVariable(named = "PRAGENT_TEST_DATABASE_URL", matches = ".+")
class ApiPostgresTest extends ApiTest {}
