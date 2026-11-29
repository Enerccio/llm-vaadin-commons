---
label: Testing
icon: beaker
order: 300
covers:
  - src/test/java/com/github/enerccio/llm/commons/test
  - src/test/java/com/github/enerccio/llm/commons/crud/OwnedCrudContract.java
  - src/test/java/com/github/enerccio/llm/commons/crud/ExtendableCrudContract.java
  - src/test/java/com/github/enerccio/llm/commons/instruct/PublicAPISignatureContract.java
  - src/test/java/com/github/enerccio/llm/commons/instruct/PublicAPISignatures.java
  - src/test/resources/META-INF/spring/test-application-config.xml
  - src/test/resources/platform-test-migration
verified: e292d81
---

# Testing

The library's tests run on the library alone: they boot a real Spring context
(`src/test/resources/META-INF/spring/test-application-config.xml`) on SQLite in `target/test-home`, with no network and
no model. The test base ships in the **test-jar**, so an application's tests use the same helpers:

```xml
<dependency>
    <groupId>io.github.enerccio</groupId>
    <artifactId>llm-vaadin-commons</artifactId>
    <version>1.0.0</version>
    <type>test-jar</type>
    <scope>test</scope>
</dependency>
```

The test XML is also the example of what an application writes for itself. An application's tests point at their own
file (`@SpringJUnitWebConfig(locations = ...)` on their own base class); on the class path their file comes first.

## `PlatformTestBase`

```java
class ExampleTest extends PlatformTestBase {

    @Test
    void ownerSeesTheirAI() throws Exception {
        User owner = login();                       // a new user, logged in
        OpenAICompatible ai = createAI();           // an AI pointing at this test's mock scenario
        llm.reply("Hello");                         // what the model answers

        loginAs(createUser());                      // someone else
        assertThat(aiService.findAllForUser()).doesNotContain(ai);
    }
}
```

| Helper | |
|---|---|
| `createUser()`, `createUser(login, password, admin)` | A user (`DEFAULT_PASSWORD`), unique names with `uniqueName(prefix)`. |
| `login()`, `loginAdmin()`, `loginAs(user)` | Puts the user into the session bean, as a request would. Calls to admin-only services need `loginAdmin()`. |
| `setPermission(user, type, granted)`, `updatePermission(...)` | Permissions of a user. |
| `createAI()`, `createAI(scenario)` | An OpenAI-compatible AI on the mock server. |
| `llm` | This test's `MockLLMScenario`. |

## `MockLLMServer`

A fake OpenAI-compatible server, shared by the tests of a JVM (`MockLLMServer.shared()`). Each test programs its own
**scenario** (the path segment before `/v1`), so tests in parallel don't see each other's answers:

```java
llm.enqueue(MockLLMResponse.chunks("Hel", "lo").chunkDelay(Duration.ofMillis(50)),
            MockLLMResponse.toolCall("roll", "{\"sides\":20}"),
            MockLLMResponse.error(500, "down"));
llm.respondWith(request -> MockLLMResponse.text("echo " + request.getLastMessage().content()));
MockLLMRequest sent = llm.lastCompletionRequest();         // what the application sent
llm.awaitCompletionRequests(2, Duration.ofSeconds(5));     // for work on another thread
```

## Contracts

- **`OwnedCrudContract<T>`**, **`ExtendableCrudContract<T>`**: give the service, a new entity, a change and the
  checks; the contract tests create, read, update, soft delete and that other users can't see or change it (plus the
  extended attributes surviving a reload).
- **`PublicAPISignatureContract`**: the check of the `@PublicAPI` annotations ([Extendable hooks](extensions/extendable.md#the-public-api)).
  The library runs it on its own classes; an application runs it on its own class roots, with its own version as
  `from`:

```java
class PublicAPISignatureTest extends PublicAPISignatureContract {
    @Override protected List<Path> classRoots() { return List.of(PublicAPISignatures.classesOf(ExampleApp.class)); }
    @Override protected int minimumExtendableClasses() { return 10; }
}
```

## Checks of the library itself

- `BundleCompletenessTest`: every bundle of `L` has every key with the placeholders of the English text.
- `PublicAPISignatureTest`: the library's `@PublicAPI` annotations match the compiled classes.

Always run the tests with `clean` (`mvn clean test`): after a `package` or `install`, an incremental compile can leave
classes unwoven, and every `@Configurable` field is then `null`.
