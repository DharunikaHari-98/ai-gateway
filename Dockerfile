FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY . .
RUN bash ./build.sh

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd -r -u 10001 gateway
COPY --from=build /app/out/ai-gateway.jar .
USER 10001
ENV BIND_ADDRESS=0.0.0.0 PORT=8080
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "ai-gateway.jar"]
