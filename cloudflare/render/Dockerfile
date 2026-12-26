# The backend for the free version on Render. Build from the repository root:
#   docker build -f cloudflare/render/Dockerfile .

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY backend/pom.xml ./
COPY backend/src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN apk add --no-cache bash postgresql-client
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar

# Start once without a database and save the classes it loads. A free service has a tenth of a
# processor, and every later start is much faster with them.
RUN java -Djarmode=tools -jar app.jar extract --destination run && rm app.jar
WORKDIR /app/run
RUN java -Xmx180m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 \
  -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh \
  -Dspring.jpa.hibernate.ddl-auto=none \
  -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
  -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
  -Dspring.flyway.enabled=false \
  -jar app.jar && test -s app.jsa

# Same layout as the repository, so the scripts find each other
COPY cloudflare/db/ /setup/cloudflare/db/
COPY cloudflare/render/start.sh /setup/cloudflare/render/start.sh
ENV SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=3 SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=1
CMD ["/setup/cloudflare/render/start.sh"]
