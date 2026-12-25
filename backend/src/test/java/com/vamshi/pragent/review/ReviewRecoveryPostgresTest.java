package com.vamshi.pragent.review;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * The same checks on PostgreSQL, with the schema built by the Flyway migrations and
 * validated against the entities, as in production. Runs in CI. The database is emptied.
 */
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
class ReviewRecoveryPostgresTest extends ReviewRecoveryTest {}
