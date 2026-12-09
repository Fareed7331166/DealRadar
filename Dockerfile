# Builds and runs the DealRadar server (:server). Deploy with:
#   gcloud run deploy dealradar-api --source . --region asia-south1 ...   (see docs/BACKEND.md)
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY . .
# The wrapper script may not be marked executable when the project was zipped or checked out on Windows, so call it through sh.
RUN sh ./gradlew :server:installDist --no-daemon -q

FROM eclipse-temurin:17-jre
RUN useradd --system --no-create-home app
COPY --from=build /src/server/build/install/dealradar-server /app
USER app
ENV PORT=8080
EXPOSE 8080
CMD ["/app/bin/dealradar-server"]
