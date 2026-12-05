---
label: Getting started
icon: rocket
order: 950
covers:
  - pom.xml
  - src/main/java/com/github/enerccio/llm/commons/utils/BuildInfo.java
  - src/main/java/com/github/enerccio/llm/commons/Configuration.java
  - src/main/java/com/github/enerccio/llm/commons/bound/SessionCookie.java
  - src/main/java/com/github/enerccio/llm/commons/bound/SessionTrackingListener.java
  - src/main/java/com/github/enerccio/llm/commons/ui/main
  - src/test/resources/META-INF/spring/test-application-config.xml
  - src/test/resources/platform-test
  - src/test/resources/platform-test-migration
verified: 728e05c
---

# Getting started

The library is a JAR, not a framework that starts by itself: it ships **no Spring XML, no persistence unit, no
migrations and no servlet**. The application writes those, and the library's own test configuration
(`src/test/resources/META-INF/spring/test-application-config.xml`) is the complete example to start from. This page
walks through the pieces in the order an application needs them.

## 1. The dependency

The library is not published to a Maven repository. Add it to the application's repository as a **git submodule** and
build it from source:

```sh
git submodule add https://github.com/Enerccio/llm-vaadin-commons.git platform
git submodule update --init                    # in every fresh clone or worktree
mvn install -DskipTests -f platform/pom.xml    # the JAR and the test-jar into ~/.m2
```

Or list `platform/protocol` and `platform` as `<module>`s of the application's aggregator POM (in that order), so one
`mvn install` builds them in order. `protocol` is the wire format of the login of clients
(`io.github.enerccio:llm-vaadin-commons-protocol`, same version), a separate POM the platform depends on: built alone,
it is installed first (`mvn install -DskipTests -f platform/protocol/pom.xml`).

```xml
<properties>
  <llm-vaadin-commons.version>1.0.0</llm-vaadin-commons.version>
</properties>

<dependency>
  <groupId>io.github.enerccio</groupId>
  <artifactId>llm-vaadin-commons</artifactId>
  <version>${llm-vaadin-commons.version}</version>
</dependency>
<dependency>
  <groupId>io.github.enerccio</groupId>
  <artifactId>llm-vaadin-commons</artifactId>
  <version>${llm-vaadin-commons.version}</version>
  <type>test-jar</type>
  <scope>test</scope>
</dependency>
```

The library brings Vaadin, Spring, Hibernate, Flyway, SQLite, Felix and the rest as its dependencies. The servlet
API is `provided`: the container (Jetty) supplies it.

The application's build has to do two things the library's build does for its own classes:

- **AspectJ compile-time weaving** (`aspectj-maven-plugin` with `spring-aspects` as an aspect library), so that
  `@Configurable` classes of the application get their `@Autowired` fields. See
  [Architecture](architecture.md#configurable-and-weaving).
- **`BuildTimeWeaver`** in `process-classes` (an `exec-maven-plugin` run of
  `com.github.enerccio.llm.commons.instruct.BuildTimeWeaver` over `target/classes`), if the application has
  `@Extendable` classes of its own. See [Extendable hooks](extensions/extendable.md).

Compile with `-parameters`, and keep local variable tables (`preserveAllLocals` for ajc): plugins read method
arguments and locals by name.

## 2. The application names itself

Put `META-INF/build-info/build-info.properties` on the class path, filtered by Maven:

```properties
application-name=Example
application-id=example
application-manual=https://example.org/manual/
example-version=${project.version}
example-build-timestamp=${maven.build.timestamp}
```

`BuildInfo.current()` reads it (with `git.properties` of `git-commit-id-plugin` for the commit). The **id** is the
prefix of every name the library stores or reads, so pick it once and keep it:

| Name | Built from the id `example` |
|---|---|
| System property / environment setting | `example.<name>` / `EXAMPLE_<NAME>` (`BuildInfo.setting(name)`) |
| Data folder | `~/.example` (`Configuration.defaultFolderName`) |
| Saved-login cookies | `_example_rememberMe_*` |
| Browser storage keys | `example.<name>` |
| Database backups | `example-*.sqlite`, `example-scheduled-*.sqlite` |
| Label of the derived secrets | `example:` (`Configuration.secretLabel`) |
| Realm of the HTTP API, notification source | `example` |

Without the file the application is called *LLM Vaadin Commons* with the id `llmc`. See
[Configuration](configuration.md).

## 3. Spring XML

The application's root context is XML (`XmlWebApplicationContext`). Copy the library's test configuration and adapt it;
its parts:

| Part | Beans |
|---|---|
| Container | `<context:annotation-config/>`, `<context:spring-configured/>` (for `@Configurable`), `<task:annotation-driven/>`, `<aop:aspectj-autoproxy proxy-target-class="true"/>`, a component scan of the application's packages |
| Session | `configuration` (`Configuration`), `applicationPoint`, `sessionManager`, the session-scoped `sessionPoint` (the application's subclass of `SessionPoint`) and `user` (`User`), both with `<aop:scoped-proxy/>`, `applicationInitializer` |
| Localization | `localization` (`LocalizationImpl`) with the bundles: the library's `LocalizationBundleEN`, `JP`, `FR`, `ES`, `DE`, `KO`, `IT` and the application's own |
| Data | the SQLite data source and the write data source, `ReadWriteRoutingDataSource`, Flyway (`configuration.flywayConfiguration(dataSource)`), the entity manager factory with the application's `persistence.xml`, `JpaTransactionManager` with the qualifier `common` and `ReadWriteRoutingDataSource$Dialect` |
| Services | one bean per repository and service implementation the application uses: `JpaUserRepository`, `UserServiceImpl`, `AIServiceImpl`, `InferenceServicesImpl`, `TemplateServiceImpl`, `CleanupServiceImpl`, ..., the login of clients (`apiAccessService`, `ApiAccessServiceImpl`; `deviceAuthorizationService`, `DeviceAuthorizationServiceImpl`; optionally `apiConfiguration`, and `authorizationCodeService`, `AuthorizationCodeServiceImpl`, for MCP clients, see [HTTP API](api.md#clients)) and the registries of the places plugins use (`UserExtensionContainer`, `InferenceScopeActions`, see [Places in the UI](extensions/index.md#places-in-the-ui)) (component scan does **not** pick up service implementations) |

The transaction manager's qualifier `common` is what `@CommonTx` names; see
[Architecture](architecture.md#transactions).

## 4. Entities and schema

`persistence.xml` lists the library's entities the application uses (`User`, `Permission`, `ApiKey`, `AI`,
`OpenAICompatible`, `ExtensionAI`, `Protocol`, `ChatCompletionProtocol`, `Usage`, `Setting`, `Resource`, `Tag`,
`TagRelation`, `Job`, `JobCall`, `Gpu`, `GpuLock`, `GpuStep`, `AppSettings`, `NotificationSettings`), its own entities,
and its subclass of `BaseUserSetting` (the per-user settings; the tests use `TestUserSetting`). Hibernate only **validates** the schema
(`hibernate.hbm2ddl.auto=validate`); the tables come from the application's Flyway migrations.

The library has no migrations of its own. `src/test/resources/platform-test-migration/V1__platform.sql` is the SQL of
its tables, which an application can start its `V1` from. Tell the configuration where the migrations are and which
tables make a database "ours" (for restores):

```xml
<bean name="configuration" class="com.github.enerccio.llm.commons.Configuration">
    <property name="databaseSchema">
        <bean class="com.github.enerccio.llm.commons.DatabaseCheck$Schema">
            <constructor-arg index="0" value="classpath:migration" />
            <constructor-arg index="1" value="#{T(com.github.enerccio.llm.commons.DatabaseCheck$Schema).PLATFORM.coreTables()}" />
        </bean>
    </property>
</bean>
```

New fields of the application's entities should usually be [extended attributes](entities-and-services.md#extended-attributes),
which need no migration.

## 5. The web application

A `WebApplicationInitializer` starts the Spring context and the library's servlets:

```java
public class ExampleInitializer implements WebApplicationInitializer {
    @Override
    public void onStartup(ServletContext servletContext) {
        SessionCookie.configure(servletContext, null);          // JSESSIONID unless EXAMPLE_SESSION_COOKIE says another
        XmlWebApplicationContext root = new XmlWebApplicationContext();
        root.setConfigLocations("/WEB-INF/classes/META-INF/spring/application-config.xml");
        servletContext.addListener(new ContextLoaderListener(root));
        servletContext.addListener(new RequestContextListener());
        servletContext.addListener(new SessionTrackingListener(root));
        servletContext.addServlet("HealthServlet", new HealthServlet()).addMapping(HealthServlet.PATH);
        servletContext.addServlet("ApiServlet", new ApiServlet()).addMapping(ApiServlet.PATH);
        servletContext.addServlet("OAuthServlet", new OAuthServlet()).addMapping(OAuthServlet.PATHS);
    }
}
```

Add a `VaadinServlet` subclass for `/*` (`asyncSupported = true`) and an `AppShellConfigurator` with the application's
theme, `@Push` and the stylesheet that `@import`s the library's `platform-styles.css` first
([User interface](ui.md#styles)).

## 6. Pages that log in

A page of the application extends `LoginCheckRoute`: it shows the login form until the user is logged in (also from a
saved-login cookie) and then the page. The subclass supplies what names the application:

| Method | |
|---|---|
| `getAppTitle()` | The title above the form. |
| `getAppDescription()` | The line under it. |
| `getAppAdditionalInformation()` | The small line at the bottom, usually `BuildInfo.current().getNamedShortText()` (*Example 1.0.0 (abc1234)*). |
| `authenticate(user, password)`, `proceedWithLogin(user)` | Check the password (through `UserService`) and open the page. |

The library's own pages work the same way: `JobsView` (the running jobs and runs, for administrators) is abstract and
has no route, so an application that wants it adds a subclass:

```java
@Route("jobs")
@Configurable(preConstruction = true)
public class ExampleJobsView extends JobsView {
    @Override protected String getAppTitle() { return "Example"; }
    @Override protected String getAppDescription() { return "Writing with models"; }
    @Override protected String getAppAdditionalInformation() { return BuildInfo.current().getNamedShortText(); }
}
```

## 7. Tests

Depend on the test-jar, put the application's wiring into `src/test/resources/META-INF/spring/test-application-config.xml`
and extend `PlatformTestBase`. See [Testing](testing.md).
