FROM maven:3.10.2-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn -B -ntp package

FROM tomcat:11.0.29-jre21-temurin
COPY --from=build /build/target/somtodo/ /usr/local/tomcat/webapps/somtodo/

EXPOSE 8080
CMD ["sh", "-ec", "umask 077; cp /etc/secrets/context.properties /usr/local/tomcat/webapps/somtodo/WEB-INF/classes/context.properties; exec catalina.sh run"]
