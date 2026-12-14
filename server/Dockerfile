FROM gradle:8.13-jdk17 AS build
WORKDIR /workspace
COPY . .
RUN gradle --no-daemon installDist

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /workspace/build/install/solracmusic-server/ ./
RUN mkdir -p /app/data/artifacts
EXPOSE 8080
ENV PORT=8080
CMD ["./bin/solracmusic-server"]
