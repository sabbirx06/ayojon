# Ayojon

Ayojon helps people in Bangladesh find events, plan their weekend and keep track of what they attended.
It is a CSE470 project built with Java 21, Spring Boot, PostgreSQL and plain HTML, CSS and JavaScript.

## Run it

You need Java 21 and an internet connection. You do not need to install Maven: the `mvnw` files download it.

1. Copy `src/main/resources/application.properties.example` to `application.properties` in the same folder.
2. Put the database password in it, and set `spring.jpa.hibernate.ddl-auto=none`.
3. Start the app:
   - Windows: `.\mvnw.cmd spring-boot:run`
   - Mac or Linux: `./mvnw spring-boot:run`
4. Open http://localhost:8081. Press `Ctrl+C` in the terminal to stop.

After changing Java code, stop the app and start it again. After changing HTML, CSS or JavaScript, restart it too,
then refresh the page with `Ctrl+F5`.

## Where things are

| Folder or file | What it holds |
| --- | --- |
| `pom.xml` | The list of libraries Maven downloads |
| `src/main/java/com/ayojon/controller` | Receives browser requests and sends back answers |
| `src/main/java/com/ayojon/model` | Data classes, and the `...Repository` classes that hold all SQL |
| `src/main/java/com/ayojon/config` | Login and access rules |
| `src/main/resources/static` | The website: `index.html`, `styles.css` and `assets/js` |
| `src/main/resources/schema.sql` | The database tables |

One request travels like this:

```
page (assets/js) -> controller -> repository -> database
```

## Setting up an existing database

Run these parts of [schema.sql](src/main/resources/schema.sql) once. They are safe to run again.

- **Badges (F3):** the attendance milestone seed and backfill statements.
- **Vouchers (F4):** the demo sponsor voucher at the end of the file. Its code is only an example.
- **Dispute reports (F14):** the `uq_dispute_report_open` index, which stops the same report being filed twice.

More detail: [how the project is organised](docs/mvc-architecture.md), [the class diagram](class-diagram/Ayojon_Class_Diagram.png) and [the database diagram](docs/database/EER_DIAGRAM.md).
