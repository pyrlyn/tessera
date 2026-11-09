// Demo data: a small Kotlin web service called "orbit". Dates are fixed so snapshots never change.

private const val D = "\$" // a literal dollar sign inside the sample sources

fun mockProject(): FileSystem = buildFileSystem("orbit", "2026-11-09 09:41") {
    dir(".github", "2026-10-02 16:20") {
        dir("workflows", "2026-10-02 16:20") {
            file("ci.yml", "2026-10-02 16:20", CI_YML)
            file("release.yml", "2026-09-12 11:05", RELEASE_YML)
        }
    }
    file(".editorconfig", "2026-06-01 10:00", EDITORCONFIG)
    file(".gitignore", "2026-08-14 10:02", GITIGNORE)
    dir("docs", "2026-11-04 15:37") {
        file("architecture.md", "2026-11-04 15:37", ARCHITECTURE_MD)
        file("getting-started.md", "2026-10-21 09:14", GETTING_STARTED_MD)
        dir("images", "2026-10-21 09:10") {
            binary("dataflow.svg", "2026-10-21 09:10", 18_412, "SVG drawing", "960 x 540")
            binary("overview.png", "2026-10-20 18:03", 241_877, "PNG image", "1600 x 900", "24-bit")
        }
    }
    dir("gradle", "2026-10-30 12:48") {
        dir("wrapper", "2026-07-03 08:30") {
            binary("gradle-wrapper.jar", "2026-07-03 08:30", 43_583, "Java archive", "61 entries")
            file("gradle-wrapper.properties", "2026-07-03 08:30", WRAPPER_PROPERTIES)
        }
        file("libs.versions.toml", "2026-10-30 12:48", LIBS_TOML)
    }
    dir("logs", "2026-11-09 09:42") {
        file("server.log", "2026-11-09 09:42", SERVER_LOG)
    }
    dir("scripts", "2026-09-28 17:55") {
        file("deploy.sh", "2026-09-28 17:55", DEPLOY_SH)
        file("seed-db.sh", "2026-08-30 13:21", SEED_SH)
    }
    dir("src", "2026-11-09 09:30") {
        dir("main", "2026-11-09 09:30") {
            dir("kotlin", "2026-11-09 09:30") {
                dir("orbit", "2026-11-09 09:30") {
                    dir("config", "2026-10-11 10:44") {
                        file("Config.kt", "2026-10-11 10:44", CONFIG_KT)
                        file("Env.kt", "2026-09-02 14:09", ENV_KT)
                    }
                    dir("db", "2026-11-08 17:45") {
                        file("Database.kt", "2026-10-11 10:51", DATABASE_KT)
                        file("Migrations.kt", "2026-11-08 17:45", MIGRATIONS_KT)
                        file("UserRepository.kt", "2026-11-08 16:02", USER_REPOSITORY_KT)
                    }
                    dir("model", "2026-11-08 15:20") {
                        file("Session.kt", "2026-11-08 15:20", SESSION_KT)
                        file("User.kt", "2026-10-29 11:37", USER_KT)
                    }
                    file("Main.kt", "2026-10-11 10:40", MAIN_KT)
                    file("Routes.kt", "2026-11-09 09:30", ROUTES_KT)
                    file("Server.kt", "2026-11-08 18:12", SERVER_KT)
                }
            }
            dir("resources", "2026-11-08 17:45") {
                dir("db", "2026-11-08 17:45") {
                    file("V1__init.sql", "2026-08-30 13:02", V1_SQL)
                    file("V2__sessions.sql", "2026-11-08 17:45", V2_SQL)
                }
                file("application.conf", "2026-10-11 10:38", APPLICATION_CONF)
                file("logback.xml", "2026-07-03 08:41", LOGBACK_XML)
            }
        }
        dir("test", "2026-11-08 16:10") {
            dir("kotlin", "2026-11-08 16:10") {
                dir("orbit", "2026-11-08 16:10") {
                    file("RoutesTest.kt", "2026-11-07 10:26", ROUTES_TEST_KT)
                    file("UserRepositoryTest.kt", "2026-11-08 16:10", USER_REPOSITORY_TEST_KT)
                }
            }
        }
    }
    file("CHANGELOG.md", "2026-11-04 15:52", CHANGELOG_MD)
    file("LICENSE", "2026-06-01 10:00", LICENSE)
    file("README.md", "2026-11-04 15:50", README_MD)
    file("build.gradle.kts", "2026-10-30 12:51", BUILD_GRADLE)
    file("gradle.properties", "2026-07-03 08:30", GRADLE_PROPERTIES)
    file("settings.gradle.kts", "2026-06-01 10:00", SETTINGS_GRADLE)
}

private const val SERVER_KT = """
    package orbit

    import io.ktor.server.application.Application
    import io.ktor.server.application.install
    import io.ktor.server.engine.embeddedServer
    import io.ktor.server.netty.Netty
    import io.ktor.server.plugins.callloging.CallLogging
    import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
    import io.ktor.serialization.kotlinx.json.json
    import orbit.config.Config
    import orbit.db.Database

    /** Starts the HTTP server and blocks until it is stopped. */
    fun startServer(config: Config) {
        val db = Database.connect(config.database)
        db.migrate()
        embeddedServer(Netty, port = config.port, host = config.host) {
            module(db)
        }.start(wait = true)
    }

    /** Plugins and routes, shared with the tests. */
    fun Application.module(db: Database) {
        install(CallLogging)
        install(ContentNegotiation) { json() }
        routes(db.users, db.sessions)
        log.info("orbit ready on port ${D}{environment.config.port}")
    }
"""

private const val MAIN_KT = """
    package orbit

    import orbit.config.Config
    import orbit.config.Env

    fun main(args: Array<String>) {
        val env = Env.fromSystem()
        val config = Config.load(env, args)
        println("Starting orbit ${D}{config.version} (${D}{env.name})")
        startServer(config)
    }
"""

private const val ROUTES_KT = """
    package orbit

    import io.ktor.http.HttpStatusCode
    import io.ktor.server.application.Application
    import io.ktor.server.request.receive
    import io.ktor.server.response.respond
    import io.ktor.server.routing.*
    import orbit.db.SessionRepository
    import orbit.db.UserRepository
    import orbit.model.NewUser

    fun Application.routes(users: UserRepository, sessions: SessionRepository) = routing {
        get("/health") { call.respond(mapOf("status" to "ok")) }

        route("/api/users") {
            get { call.respond(users.all()) }
            get("/{id}") {
                val id = call.parameters["id"]?.toLongOrNull()
                val user = id?.let { users.find(it) }
                if (user == null) call.respond(HttpStatusCode.NotFound)
                else call.respond(user)
            }
            post {
                val created = users.create(call.receive<NewUser>())
                call.respond(HttpStatusCode.Created, created)
            }
        }

        route("/api/sessions") {
            post { call.respond(HttpStatusCode.Created, sessions.open()) }
            delete("/{token}") {
                sessions.close(call.parameters["token"]!!)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
"""

private const val CONFIG_KT = """
    package orbit.config

    /** Settings read from application.conf, overridable with environment variables. */
    data class Config(
        val host: String,
        val port: Int,
        val version: String,
        val database: DatabaseConfig,
    ) {
        companion object {
            fun load(env: Env, args: Array<String>): Config {
                val port = args.firstOrNull { it.startsWith("--port=") }
                    ?.substringAfter('=')?.toInt() ?: env.int("ORBIT_PORT", 8080)
                return Config(
                    host = env.string("ORBIT_HOST", "0.0.0.0"),
                    port = port,
                    version = "1.4.0",
                    database = DatabaseConfig.from(env),
                )
            }
        }
    }

    data class DatabaseConfig(val url: String, val user: String, val poolSize: Int) {
        companion object {
            fun from(env: Env) = DatabaseConfig(
                url = env.string("DB_URL", "jdbc:postgresql://localhost:5432/orbit"),
                user = env.string("DB_USER", "orbit"),
                poolSize = env.int("DB_POOL", 8),
            )
        }
    }
"""

private const val ENV_KT = """
    package orbit.config

    /** Environment variables with typed defaults. */
    class Env(val name: String, private val vars: Map<String, String>) {
        fun string(key: String, default: String): String = vars[key] ?: default
        fun int(key: String, default: Int): Int = vars[key]?.toIntOrNull() ?: default

        companion object {
            fun fromSystem() = Env(System.getenv("ORBIT_ENV") ?: "dev", System.getenv())
        }
    }
"""

private const val DATABASE_KT = """
    package orbit.db

    import com.zaxxer.hikari.HikariConfig
    import com.zaxxer.hikari.HikariDataSource
    import orbit.config.DatabaseConfig

    class Database private constructor(private val pool: HikariDataSource) {
        val users = UserRepository(pool)
        val sessions = SessionRepository(pool)

        fun migrate() = Migrations(pool).run()

        companion object {
            fun connect(config: DatabaseConfig): Database {
                val hikari = HikariConfig().apply {
                    jdbcUrl = config.url
                    username = config.user
                    maximumPoolSize = config.poolSize
                }
                return Database(HikariDataSource(hikari))
            }
        }
    }
"""

private const val MIGRATIONS_KT = """
    package orbit.db

    import javax.sql.DataSource
    import org.flywaydb.core.Flyway

    /** Applies the SQL files in resources/db in version order. */
    class Migrations(private val source: DataSource) {
        fun run() {
            Flyway.configure()
                .dataSource(source)
                .locations("classpath:db")
                .baselineOnMigrate(true)
                .load()
                .migrate()
        }
    }
"""

private const val USER_REPOSITORY_KT = """
    package orbit.db

    import javax.sql.DataSource
    import orbit.model.NewUser
    import orbit.model.User

    class UserRepository(private val source: DataSource) {
        fun all(): List<User> = query("SELECT id, email, name, created_at FROM users ORDER BY id")

        fun find(id: Long): User? =
            query("SELECT id, email, name, created_at FROM users WHERE id = ?", id).firstOrNull()

        fun create(user: NewUser): User = source.connection.use { c ->
            c.prepareStatement("INSERT INTO users (email, name) VALUES (?, ?) RETURNING *").run {
                setString(1, user.email)
                setString(2, user.name)
                executeQuery().use { it.next(); User.from(it) }
            }
        }

        private fun query(sql: String, vararg params: Any): List<User> = source.connection.use { c ->
            val st = c.prepareStatement(sql)
            params.forEachIndexed { i, p -> st.setObject(i + 1, p) }
            st.executeQuery().use { rs -> buildList { while (rs.next()) add(User.from(rs)) } }
        }
    }
"""

private const val USER_KT = """
    package orbit.model

    import java.sql.ResultSet
    import kotlinx.serialization.Serializable

    @Serializable
    data class User(val id: Long, val email: String, val name: String, val createdAt: String) {
        companion object {
            fun from(rs: ResultSet) = User(
                id = rs.getLong("id"),
                email = rs.getString("email"),
                name = rs.getString("name"),
                createdAt = rs.getTimestamp("created_at").toInstant().toString(),
            )
        }
    }

    @Serializable
    data class NewUser(val email: String, val name: String)
"""

private const val SESSION_KT = """
    package orbit.model

    import kotlinx.serialization.Serializable

    /** A login session; tokens expire after [ttlMinutes]. */
    @Serializable
    data class Session(val token: String, val userId: Long, val ttlMinutes: Int = 60)
"""

private const val ROUTES_TEST_KT = """
    package orbit

    import io.ktor.client.request.get
    import io.ktor.http.HttpStatusCode
    import io.ktor.server.testing.testApplication
    import kotlin.test.Test
    import kotlin.test.assertEquals

    class RoutesTest {
        @Test
        fun healthIsOk() = testApplication {
            application { module(TestDatabase.create()) }
            assertEquals(HttpStatusCode.OK, client.get("/health").status)
        }

        @Test
        fun unknownUserIsNotFound() = testApplication {
            application { module(TestDatabase.create()) }
            assertEquals(HttpStatusCode.NotFound, client.get("/api/users/999").status)
        }
    }
"""

private const val USER_REPOSITORY_TEST_KT = """
    package orbit

    import kotlin.test.Test
    import kotlin.test.assertEquals
    import orbit.model.NewUser

    class UserRepositoryTest {
        private val db = TestDatabase.create()

        @Test
        fun createdUsersAreListed() {
            db.users.create(NewUser("ada@example.com", "Ada"))
            db.users.create(NewUser("linus@example.com", "Linus"))
            assertEquals(listOf("Ada", "Linus"), db.users.all().map { it.name })
        }
    }
"""

private const val V1_SQL = """
    -- Users of the service.
    CREATE TABLE users (
        id          BIGSERIAL PRIMARY KEY,
        email       TEXT NOT NULL UNIQUE,
        name        TEXT NOT NULL,
        created_at  TIMESTAMP NOT NULL DEFAULT now()
    );

    CREATE INDEX users_email_idx ON users (email);
"""

private const val V2_SQL = """
    -- Login sessions, removed when they expire.
    CREATE TABLE sessions (
        token       TEXT PRIMARY KEY,
        user_id     BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
        expires_at  TIMESTAMP NOT NULL
    );

    CREATE INDEX sessions_user_idx ON sessions (user_id);
"""

private const val APPLICATION_CONF = """
    # Defaults for local development; production overrides them with environment variables.
    ktor {
        deployment {
            host = "0.0.0.0"
            port = 8080
            port = ${D}{?ORBIT_PORT}
        }
        application {
            modules = [ orbit.ServerKt.module ]
        }
    }

    database {
        url = "jdbc:postgresql://localhost:5432/orbit"
        user = "orbit"
        poolSize = 8
    }
"""

private const val LOGBACK_XML = """
    <configuration>
        <appender name="STDOUT" class="ch.qos.logback.core.ConsoleAppender">
            <encoder>
                <pattern>%d{HH:mm:ss.SSS} %-5level %logger{20} - %msg%n</pattern>
            </encoder>
        </appender>
        <appender name="FILE" class="ch.qos.logback.core.FileAppender">
            <file>logs/server.log</file>
            <encoder>
                <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level %logger{20} - %msg%n</pattern>
            </encoder>
        </appender>
        <root level="INFO">
            <appender-ref ref="STDOUT" />
            <appender-ref ref="FILE" />
        </root>
    </configuration>
"""

private const val SERVER_LOG = """
    2026-11-09 09:41:58.204 INFO  orbit.Main - Starting orbit 1.4.0 (dev)
    2026-11-09 09:41:58.611 INFO  o.f.c.i.c.DbMigrate - Current version of schema "public": 2
    2026-11-09 09:41:58.613 INFO  o.f.c.i.c.DbMigrate - Schema "public" is up to date
    2026-11-09 09:41:59.020 INFO  ktor.application - Responding at http://0.0.0.0:8080
    2026-11-09 09:41:59.021 INFO  ktor.application - orbit ready on port 8080
    2026-11-09 09:42:03.477 INFO  orbit.Routes - GET /health 200 (2 ms)
    2026-11-09 09:42:07.912 INFO  orbit.Routes - GET /api/users 200 (14 ms)
    2026-11-09 09:42:11.336 WARN  orbit.Routes - GET /api/users/abc 404 (1 ms)
"""

private const val CI_YML = """
    name: CI
    on:
      push:
        branches: [ main ]
      pull_request:

    jobs:
      build:
        runs-on: ubuntu-latest
        services:
          postgres:
            image: postgres:16
            env:
              POSTGRES_USER: orbit
              POSTGRES_PASSWORD: orbit
            ports: [ "5432:5432" ]
        steps:
          - uses: actions/checkout@v4
          - uses: actions/setup-java@v4
            with:
              distribution: temurin
              java-version: 21
          - run: ./gradlew check --no-daemon
"""

private const val RELEASE_YML = """
    name: Release
    on:
      push:
        tags: [ "v*" ]

    jobs:
      publish:
        runs-on: ubuntu-latest
        steps:
          - uses: actions/checkout@v4
          - run: ./gradlew installDist
          - run: scripts/deploy.sh production
"""

private const val EDITORCONFIG = """
    root = true

    [*]
    indent_style = space
    indent_size = 4
    insert_final_newline = true

    [*.{yml,yaml}]
    indent_size = 2
"""

private const val GITIGNORE = """
    # Build output
    build/
    .gradle/
    *.class

    # IDE
    .idea/
    *.iml

    # Local data
    logs/
    .env
"""

private const val ARCHITECTURE_MD = """
    # Architecture

    orbit is a single Ktor service in front of PostgreSQL.

    ## Layers

    - **Routes** turn HTTP requests into repository calls.
    - **Repositories** own the SQL; one per table.
    - **Migrations** run at startup with Flyway.

    ## Request flow

    1. Netty accepts the connection.
    2. `CallLogging` records method, path and status.
    3. The route handler talks to a repository.
    4. The response is encoded as JSON.

    See `images/dataflow.svg` for a diagram.
"""

private const val GETTING_STARTED_MD = """
    # Getting started

    You need JDK 21 and Docker.

    ```sh
    docker run -d -p 5432:5432 -e POSTGRES_PASSWORD=orbit postgres:16
    scripts/seed-db.sh
    ./gradlew run
    ```

    Then open http://localhost:8080/health.
"""

private const val README_MD = """
    # orbit

    A small user and session service built with Ktor and PostgreSQL.

    ## Features

    - REST API for users and login sessions
    - Schema migrations with Flyway
    - Structured request logs

    ## Development

    ```sh
    ./gradlew run          # start on port 8080
    ./gradlew check        # tests and lint
    ```

    Read `docs/getting-started.md` for the full setup.
"""

private const val CHANGELOG_MD = """
    # Changelog

    ## 1.4.0 - 2026-11-04
    - Sessions API (`POST /api/sessions`, `DELETE /api/sessions/{token}`)
    - Request logs are written to `logs/server.log`

    ## 1.3.2 - 2026-10-11
    - Fix: the port from `--port=` was ignored

    ## 1.3.0 - 2026-09-12
    - Configuration through environment variables
"""

private const val LICENSE = """
    MIT License

    Copyright (c) 2026 The orbit authors

    Permission is hereby granted, free of charge, to any person obtaining a copy of this
    software and associated documentation files, to deal in the Software without
    restriction, subject to the conditions in the full license text.
"""

private const val BUILD_GRADLE = """
    plugins {
        alias(libs.plugins.kotlin.jvm)
        alias(libs.plugins.kotlin.serialization)
        application
    }

    group = "dev.orbit"
    version = "1.4.0"

    application {
        mainClass.set("orbit.MainKt")
    }

    dependencies {
        implementation(libs.ktor.server.netty)
        implementation(libs.ktor.server.content.negotiation)
        implementation(libs.ktor.serialization.json)
        implementation(libs.hikari)
        implementation(libs.flyway)
        runtimeOnly(libs.postgresql)
        runtimeOnly(libs.logback)
        testImplementation(libs.ktor.server.test.host)
        testImplementation(kotlin("test"))
    }

    kotlin {
        jvmToolchain(21)
    }
"""

private const val SETTINGS_GRADLE = """
    rootProject.name = "orbit"

    dependencyResolutionManagement {
        repositories { mavenCentral() }
    }
"""

private const val GRADLE_PROPERTIES = """
    org.gradle.jvmargs=-Xmx2g
    org.gradle.caching=true
    kotlin.code.style=official
"""

private const val WRAPPER_PROPERTIES = """
    distributionBase=GRADLE_USER_HOME
    distributionPath=wrapper/dists
    distributionUrl=https\://services.gradle.org/distributions/gradle-8.14-bin.zip
    zipStoreBase=GRADLE_USER_HOME
    zipStorePath=wrapper/dists
"""

private const val LIBS_TOML = """
    [versions]
    kotlin = "2.2.20"
    ktor = "3.3.1"
    flyway = "11.14.0"

    [libraries]
    ktor-server-netty = { module = "io.ktor:ktor-server-netty", version.ref = "ktor" }
    ktor-server-content-negotiation = { module = "io.ktor:ktor-server-content-negotiation", version.ref = "ktor" }
    ktor-serialization-json = { module = "io.ktor:ktor-serialization-kotlinx-json", version.ref = "ktor" }
    ktor-server-test-host = { module = "io.ktor:ktor-server-test-host", version.ref = "ktor" }
    hikari = "com.zaxxer:HikariCP:7.0.2"
    flyway = { module = "org.flywaydb:flyway-database-postgresql", version.ref = "flyway" }
    postgresql = "org.postgresql:postgresql:42.7.8"
    logback = "ch.qos.logback:logback-classic:1.5.19"

    [plugins]
    kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }
    kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
"""

private const val DEPLOY_SH = """
    #!/usr/bin/env bash
    # Builds the distribution and copies it to the target host.
    set -euo pipefail

    TARGET="${D}{1:-staging}"
    HOST="orbit-${D}TARGET.internal"

    ./gradlew installDist
    rsync -az --delete build/install/orbit/ "deploy@${D}HOST:/opt/orbit/"
    ssh "deploy@${D}HOST" 'sudo systemctl restart orbit'
    echo "Deployed to ${D}HOST"
"""

private const val SEED_SH = """
    #!/usr/bin/env bash
    # Fills a local database with a few demo users.
    set -euo pipefail

    psql "postgresql://orbit:orbit@localhost:5432/orbit" <<'SQL'
    INSERT INTO users (email, name) VALUES
        ('ada@example.com', 'Ada Lovelace'),
        ('grace@example.com', 'Grace Hopper'),
        ('linus@example.com', 'Linus Torvalds');
    SQL
"""
