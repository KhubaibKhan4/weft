# Build the program first: ./gradlew :portal-server:installDist
FROM eclipse-temurin:21-jre
RUN useradd --system weft
COPY build/install/portal-server /opt/portal
# Runs once, so Java can keep what it prepared. The portal then starts about a third sooner.
RUN JAVA_OPTS="-XX:+UseSerialGC -XX:ArchiveClassesAtExit=/opt/portal/classes.jsa" timeout 15 /opt/portal/bin/portal-server > /dev/null 2>&1; test -s /opt/portal/classes.jsa
ARG WEFT_BUILD_REVISION
ENV WEFT_BUILD_REVISION=${WEFT_BUILD_REVISION}
USER weft
EXPOSE 8080
# Takes less memory, for small servers. Set JAVA_OPTS to change it. TieredStopAtLevel=1 would start sooner, but makes passwords ten times slower.
ENV JAVA_OPTS="-XX:+UseSerialGC -XX:MaxRAMPercentage=50 -Xss512k -XX:SharedArchiveFile=/opt/portal/classes.jsa"
CMD ["/opt/portal/bin/portal-server"]
