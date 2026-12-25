# Build the program first: ./gradlew :portal-server:installDist
FROM eclipse-temurin:21-jre
RUN useradd --system weft
COPY build/install/portal-server /opt/portal
USER weft
EXPOSE 8080
CMD ["/opt/portal/bin/portal-server"]
