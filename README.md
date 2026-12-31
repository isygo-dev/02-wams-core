# 02-wams-core

> WAMS Core microservices.

# Technology Stack

 Component       | Technology 
-----------------|------------
 Java            | 17         
 Spring Boot     | 3.2.1      
 Spring security | 6.1.1      
 Postgres SQL    | 17         
 Hibernate       | 6.2.2      
 Maven           | 3          

# Getting Started

## Prerequisites

- Install Git last version from https://git-scm.com/downloads/win
- Install Intellij IDEA last version (Ultimate or Community) from https://www.jetbrains.com/idea/download/other.html
- Install Java 17 from https://www.oracle.com/java/technologies/javase/jdk17-archive-downloads.html
- Install Docker desktop last version from https://www.docker.com/products/docker-desktop

### WAMS Core services

- Clone the WAMS Core project from https://github.com/your-org/02-wams-core.git
- Open the project with Intellij IDEA (open as maven project)
- Copy the settings.xml file from the root directory to the Maven .m2 directory
- Run: `mvn clean install` in the terminal or use the Intellij Maven GUI
- Create run configuration for all the services Starter and set the working directory to the related Target directory
  (Ultimate version will detect automatically the Springboot configurations)
- Run configurations in the order: Kms, Ims, Mms, Dms, Sms, Cms

### Docker image

- Run Docker desktop
- Build docker images

```bash
docker build -f .\09-docker\core-kms.Dockerfile -t core/kms-serv .
docker build -f .\09-docker\core-mms.Dockerfile -t core/mms-serv .
docker build -f .\09-docker\core-ims.Dockerfile -t core/ims-serv .
docker build -f .\09-docker\core-dms.Dockerfile -t core/dms-serv .
docker build -f .\09-docker\core-sms.Dockerfile -t core/sms-serv .
docker build -f .\09-docker\core-cms.Dockerfile -t core/cms-serv .


docker run --rm -p 1080:1080 -p 1025:1025 maildev/maildev
```

### Setup node

```bash
# Install nvm if you don't have it
curl -o- https://raw.githubusercontent.com/nvm-sh/nvm/v0.39.7/install.sh | bash

# Install and use Node.js 18
nvm install 18
nvm use 18

# Verify the upgrade
node -v  # Should show v18.x.x
npm -v   # Should show v9.x.x or higher

# Now run your install
npm install
```
## Maven dependency

Packages of this repository are published to GitHub Packages, only for release versions (no `-SNAPSHOT`).
For a `-SNAPSHOT`, build locally with `mvn clean install -DskipTests`.

1. Create a personal access token (classic) with the `read:packages` scope and add it to `~/.m2/settings.xml`. Never commit it.

```xml
<settings>
    <servers>
        <server>
            <id>isygo-it-github-01-wams-stack</id>
            <username>YOUR_GITHUB_USERNAME</username>
            <password>YOUR_GITHUB_TOKEN</password>
        </server>
        <server>
            <id>isygo-it-github-02-wams-core</id>
            <username>YOUR_GITHUB_USERNAME</username>
            <password>YOUR_GITHUB_TOKEN</password>
        </server>
    </servers>
</settings>
```

2. Declare the repositories in your `pom.xml` (the dependencies of this project come from the other ones):

```xml
<repositories>
    <repository>
        <id>isygo-it-github-01-wams-stack</id>
        <url>https://maven.pkg.github.com/isygo-dev/01-wams-stack</url>
    </repository>
    <repository>
        <id>isygo-it-github-02-wams-core</id>
        <url>https://maven.pkg.github.com/isygo-dev/02-wams-core</url>
    </repository>
</repositories>
```

3. Add the dependency, with the release version you need:

```xml
<dependency>
    <groupId>eu.isygo-it.services</groupId>
    <artifactId>identity-management-shared</artifactId>
    <version>WC-1.0.261228-T0840</version>
</dependency>
```

## Use in your application

### Access
This repository's packages are read with a GitHub token. If the repository is private, ask its owner for read access first.

### Choose a module
Modules: `key-management`, `identity-management`, `messaging-management`, `document-management`, `storage-management`, `calendar-management`, `plan-management` (and `process-management`, `-jpa` and `-shared` only).

| Suffix | Content | Use it when |
|---|---|---|
| `-jpa` | entities and repositories | you only need the data model |
| `-shared` | API interfaces, DTOs, enums, exceptions | you call the service from another application |
| `-starter-parent` | controllers, services, mappers, security | you build the service itself |
| `-starter-ui` | Vaadin screens | you build the web UI |

### Build a service
Use `service-stack-parent` (from `01-wams-stack`, see its README) as your parent, then add the module:

```xml
<dependency>
    <groupId>eu.isygo-it.services</groupId>
    <artifactId><module>-starter-parent</artifactId>
    <version>WC-1.0.261228-T0840</version>
</dependency>
```

The libraries are not auto-configured. Keep your main class in package `eu.isygoit` and declare:

```java
package eu.isygoit;

@SpringBootApplication
@EnableFeignClients
@EnableConfigurationProperties
@ConfigurationPropertiesScan
@EntityScan(basePackages = {"eu.isygoit.model"})
@EnableJpaRepositories(basePackages = {"eu.isygoit.repository"},
        excludeFilters = {@ComponentScan.Filter(IgnoreRepository.class)})
@PropertySource(encoding = "UTF-8", value = {"classpath:i18n/messages.properties"})
public class MyServiceStarter extends ServiceStarter {

    protected MyServiceStarter(ApplicationContextService applicationContextService, IApiExtractor apiExtractor) {
        super(applicationContextService, apiExtractor);
    }

    public static void main(String[] args) {
        SpringApplication.run(MyServiceStarter.class, args);
    }
}
```

Your application must also provide its own settings (datasource, Kafka, Eureka, config server) and the infrastructure behind them. The applications under `10-starter-test` are working references to copy from.
