<div align="center">
  <img src="src/main/resources/static/assets/branding/ayojon-180.png" alt="Ayojon logo" width="120">
  <h1>Ayojon</h1>
  <p>Find events in Bangladesh, plan your weekend and keep track of what you attended.</p>
  <p>CSE470 project by Group Infinity · Java 21 · Spring Boot · PostgreSQL · HTML, CSS and JavaScript</p>
</div>

## Team and features

| Member | Features |
| --- | --- |
| [Sabbir](https://github.com/sabbirx06) | F2 Attendance heat map<br>F3 Points, badges, leaderboard and check-in<br>F4 Sponsor vouchers<br>F19 Recommended events<br>F20 Attendance dashboard |
| [Tasnia](https://github.com/tasniaislam1343) | F5 Event search and filters<br>F6 Event page<br>F8 Trending events<br>F9 Bookmarks and collections<br>F10 Weekend planner |
| [Nawshin](https://github.com/tanawshin) | F7 Verified badge<br>F11 Time overlap warning<br>F12 Follow events and notifications<br>F15 Ratings and reviews<br>F18 Admin review of events |
| [Nora](https://github.com/Nora2810) | F1 Nearby events<br>F13 Calendar export<br>F14 Dispute reports<br>F16 Event submission<br>F17 Event changes and public history |

## Run it

You need Java 21 and an internet connection. You do not need to install Maven: the `mvnw` files download it.

1. Download the project and open its folder:
   ```
   git clone https://github.com/sabbirx06/ayojon.git
   cd ayojon
   ```
2. Copy `src/main/resources/application.properties.example` to `application.properties` in the same folder.
3. Put the database password in it, and set `spring.jpa.hibernate.ddl-auto=none`.
4. Start the app:
   - Windows: `.\mvnw.cmd spring-boot:run`
   - Mac or Linux: `./mvnw spring-boot:run`
5. Open http://localhost:8081. Press `Ctrl+C` in the terminal to stop.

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

## Class diagram

[![Class diagram](docs/class-diagram/Ayojon_Class_Diagram.png)](docs/class-diagram/Ayojon_Class_Diagram.png)

Click the picture to see it in full size. The [editable file](docs/class-diagram/Ayojon_Class_Diagram.drawio) opens in [draw.io](https://app.diagrams.net).
There is also a [database diagram](docs/database/EER_DIAGRAM.md).

## Setting up an existing database

Run these parts of [schema.sql](src/main/resources/schema.sql) once. They are safe to run again.

- **Badges (F3):** the attendance milestone seed and backfill statements.
- **Vouchers (F4):** the demo sponsor voucher at the end of the file. Its code is only an example.
- **Dispute reports (F14):** the `uq_dispute_report_open` index, which stops the same report being filed twice.
