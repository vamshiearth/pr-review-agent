# The backend image, plus the settings for Cloudflare.
# Build the base first: docker build -t pr-review-agent-api:cloudflare ../backend
FROM pr-review-agent-api:cloudflare

ENV PORT=8080 \
    SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=4 \
    SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=1 \
    SPRING_FLYWAY_DEFAULT_SCHEMA=pragent \
    JDK_JAVA_OPTIONS="-XX:MaxRAMPercentage=60 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Dspring.jpa.properties.hibernate.default_schema=pragent"
