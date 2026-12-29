ThisBuild / version      := "0.29.11"
ThisBuild / scalaVersion := "3.10.1"  // the version vql-engine 0.24.0 is built with

ThisBuild / scalacOptions ++= Seq(
  "-unchecked",
  "-deprecation",
  "-feature",
  "-Xlint:type-parameter-shadow",
  "-Xmax-inlines:64",
  // An inexhaustive match on a sealed type is a compile error, so a new case,
  // such as a new `AppError` subtype, is handled wherever it is matched (ADR-035).
  "-Wconf:msg=match may not be exhaustive:error",
  // An unused import is reported as a warning. Escalating it to an error takes
  // `-Wconf:msg=unused import:error`, which is added per module as that module
  // reaches zero, so a cleaned module cannot regress while the rest are fixed.
  "-Wunused:imports"
)

ThisBuild / libraryDependencySchemes ++= Seq(
  "dev.zio" %% "zio-json" % VersionScheme.Always,
  "dev.zio" % "zio-json_sjs1_3" % VersionScheme.Always
)

ThisBuild / testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework")


// Dependency versions
val sttpVersion       = "3.11.0"
val zioVersion        = "2.1.27"
val tapirVersion      = "1.14.1"
val zioJsonVersion    = "1.1.3"
val zioPreludeVersion = "1.0.0-RC49"
val zioLoggingVersion = "2.5.5"
val zioConfigVersion  = "4.1.2"
val quillVersion      = "4.9.0"
val ironVersion       = "3.4.1"
val zioUlidVersion    = "1.3.1"
val zioTelemetryVersion = "3.1.21"
val openTelemetryVersion = "1.68.0"
val flywayVersion     = "13.13.0"
val scalaJavaTimeVersion = "2.11.0"
val metalogVersion    = "0.10.1"  // com.risquanter:metalog-distribution (Java)
// First-party artifact (com.risquanter), exempt from the cooldown (ADR-020 §10).
val vqlEngineVersion  = "0.24.0"  // com.risquanter:vql-engine (cross-compiled)

// Common dependencies (shared between JVM and JS)
val commonDependencies = Seq(
  "com.softwaremill.sttp.tapir"   %% "tapir-sttp-client"       % tapirVersion,
  "com.softwaremill.sttp.tapir"   %% "tapir-json-zio"          % tapirVersion,
  "com.softwaremill.sttp.tapir"   %% "tapir-swagger-ui-bundle" % tapirVersion,
  "com.softwaremill.sttp.client3" %% "zio"                     % sttpVersion,
  "dev.zio"                       %% "zio"                     % zioVersion,
  "dev.zio"                       %% "zio-json"                % zioJsonVersion,
  "dev.zio"                       %% "zio-prelude"             % zioPreludeVersion,
  "dev.zio"                       %% "zio-config"              % zioConfigVersion,
  "dev.zio"                       %% "zio-config-magnolia"     % zioConfigVersion,
  "dev.zio"                       %% "zio-config-typesafe"     % zioConfigVersion,
  "dev.zio"                       %% "zio-test"                % zioVersion   % Test,
  "dev.zio"                       %% "zio-test-sbt"            % zioVersion   % Test,
  "dev.zio"                       %% "zio-test-magnolia"       % zioVersion   % Test,
  "io.github.iltotore"            %% "iron"                    % ironVersion,
  "io.github.iltotore"            %% "iron-scalacheck"         % ironVersion % Test
)

// Server-specific dependencies (JVM only)
val serverDependencies = Seq(
  "com.softwaremill.sttp.tapir"   %% "tapir-zio"                         % tapirVersion,
  "com.softwaremill.sttp.tapir"   %% "tapir-zio-http-server"             % tapirVersion,
  "com.softwaremill.sttp.tapir"   %% "tapir-sttp-stub-server"            % tapirVersion % Test,
  "dev.zio"                       %% "zio-logging"                       % zioLoggingVersion,
  "dev.zio"                       %% "zio-logging-slf4j2"                % zioLoggingVersion,
  "ch.qos.logback"                 % "logback-classic"                   % "1.6.8",
  // OpenTelemetry / ZIO Telemetry
  "dev.zio"                       %% "zio-opentelemetry"                 % zioTelemetryVersion,
  "io.opentelemetry"               % "opentelemetry-sdk"                 % openTelemetryVersion,
  "io.opentelemetry"               % "opentelemetry-sdk-trace"           % openTelemetryVersion,
  "io.opentelemetry"               % "opentelemetry-sdk-metrics"         % openTelemetryVersion,
  "io.opentelemetry"               % "opentelemetry-exporter-logging"    % openTelemetryVersion,
  "io.opentelemetry"               % "opentelemetry-exporter-otlp"       % openTelemetryVersion,
  "io.opentelemetry.semconv"       % "opentelemetry-semconv"             % "1.45.0",
  // Test dependencies
  "dev.zio"                       %% "zio-test"                          % zioVersion   % Test,
  "dev.zio"                       %% "zio-test-sbt"                      % zioVersion   % Test,
  "dev.zio"                       %% "zio-test-magnolia"                 % zioVersion   % Test,
  // Other
  "io.github.iltotore"            %% "iron-zio"                          % ironVersion,
  "org.scala-lang.modules"        %% "scala-parallel-collections"        % "1.3.0",
  "com.risquanter"                 % "metalog-distribution"              % metalogVersion,
  // HDR counter-based PRNG (pure Scala, cross-compiled)
  "com.risquanter"                %% "hdr-rng"                           % "0.1.0",
  // STTP zio-json integration for Irmin GraphQL client
  "com.softwaremill.sttp.client3" %% "zio-json"                          % sttpVersion,
  "com.bilal-fazlani"             %% "zio-ulid"                          % zioUlidVersion,
  "dev.zio"                       %% "quill-jdbc-zio"                    % quillVersion,
  "org.postgresql"                 % "postgresql"                        % "42.7.15",
  "org.flywaydb"                   % "flyway-core"                       % flywayVersion,
  "org.flywaydb"                   % "flyway-database-postgresql"        % flywayVersion
)

// Common module (cross-compiled for JVM and JS)
lazy val common = crossProject(JVMPlatform, JSPlatform)
  .crossType(CrossType.Pure)
  .in(file("modules/common"))
  .settings(
    name := "register-common",
    libraryDependencies ++= commonDependencies,
    libraryDependencies += "com.bilal-fazlani" %%% "zio-ulid" % zioUlidVersion,
    // Vague quantifier logic — cross-compiled (ADR-028)
    libraryDependencies += "com.risquanter" %%% "vql-engine" % vqlEngineVersion
  )
  .jsSettings(
    libraryDependencies ++= Seq(
      "io.github.cquiroz" %%% "scala-java-time" % scalaJavaTimeVersion
    )
  )

// Server module (JVM only)
lazy val server = (project in file("modules/server"))
  .enablePlugins(BuildInfoPlugin, NativeImagePlugin)
  .settings(
    name := "register-server",
    libraryDependencies ++= serverDependencies,
    run / fork := true,
    run / javaOptions ++= Seq(
      "-Xms512m",
      "-Xmx2g"
    ),
    buildInfoKeys := Seq[BuildInfoKey](
      version,
      "metalogDistributionVersion" -> metalogVersion
    ),
    buildInfoPackage := "com.risquanter.register",
    // Native image configuration
    Compile / mainClass := Some("com.risquanter.register.Application"),
    nativeImageInstalled := true,
    nativeImageOptions ++= Seq(
      // The builder JVM's heap. Nothing caps a build container on the
      // development host's Docker daemon, so without this the builder takes
      // its default share of the host and peaks near 11 GB resident.
      "-J-Xmx6g",
      "--no-fallback",
      "--static",
      "--libc=musl",
      "-H:+ReportExceptionStackTraces",
      "-H:+AddAllCharsets",
      "--enable-url-protocols=http,https",
      "--allow-incomplete-classpath",
      "-H:IncludeResources=application.conf",
      "-H:IncludeResources=logback.xml",
      "-H:IncludeResources=reference.conf",
      // Include Swagger UI resources
      "-H:IncludeResources=META-INF/resources/webjars/.*",
      "-H:IncludeResources=swagger-ui/.*",
      "-H:ConfigurationFileDirectories=" + (Compile / resourceDirectory).value / "META-INF" / "native-image",
      // Initialize Netty at runtime (required by Netty's own native-image config)
      "--initialize-at-run-time=io.netty",
      // Initialize logging at runtime to avoid conflicts
      "--initialize-at-run-time=org.slf4j,ch.qos.logback",
      "--verbose"
    ),
    nativeImageOutput := target.value / "register-server"
  )
  .dependsOn(common.jvm % "compile->compile;test->test")

// Server integration tests (separate subproject)
lazy val serverIt = (project in file("modules/server-it"))
  .settings(
    name := "register-server-it",
    libraryDependencies ++= Seq(
      "dev.zio" %% "zio-test"          % zioVersion % Test,
      "dev.zio" %% "zio-test-sbt"      % zioVersion % Test,
      "dev.zio" %% "zio-test-magnolia" % zioVersion % Test
      // Note: We use docker compose CLI directly (not Testcontainers) due to Docker API version issues
    ),
    publish / skip := true,
    Test / fork := true,
    Test / parallelExecution := false,
    // Docker compose CLI is invoked directly by IrminCompose.scala
    // No special env vars needed - just ensure `docker compose` is available on PATH
  )
  .dependsOn(
    server % "compile->compile;test->test",
    common.jvm % "compile->compile;test->test"
  )

// App module (ScalaJS frontend with Laminar)
lazy val app = (project in file("modules/app"))
  .enablePlugins(ScalaJSPlugin)
  .settings(
    name := "register-app",
    libraryDependencies ++= Seq(
      "com.raquo"                     %%% "laminar"           % "17.2.1",
      "com.softwaremill.sttp.tapir"   %%% "tapir-sttp-client" % tapirVersion,
      "com.softwaremill.sttp.tapir"   %%% "tapir-json-zio"    % tapirVersion,
      "com.softwaremill.sttp.client3" %%% "zio"               % sttpVersion,
      "dev.zio"                       %%% "zio-json"          % zioJsonVersion,
      "dev.zio"                       %%% "zio-prelude"       % zioPreludeVersion,
      "io.github.iltotore"            %%% "iron"              % ironVersion,
      "io.github.cquiroz"             %%% "scala-java-time"   % scalaJavaTimeVersion,
      // Test dependencies
      "dev.zio"                       %%% "zio-test"          % zioVersion   % Test,
      "dev.zio"                       %%% "zio-test-sbt"      % zioVersion   % Test
    ),
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.ESModule) },
    scalaJSUseMainModuleInitializer := true
  )
  .dependsOn(common.js % "compile->compile;test->test")

// The check of the threat models. Its base directory holds `TmCheck.scala`,
// which sbt compiles as a main source. The forked tests run in the build root,
// so a test names a model by its repository-relative path.
lazy val tmCheck = (project in file("docs/dev/threat-models/tools"))
  .settings(
    name := "tm-check",
    libraryDependencies ++= Seq(
      "dev.zio" %% "zio-json"     % zioJsonVersion,
      "dev.zio" %% "zio-test"     % zioVersion % Test,
      "dev.zio" %% "zio-test-sbt" % zioVersion % Test
    ),
    testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework"),
    Test / fork          := true,
    Test / baseDirectory := (ThisBuild / baseDirectory).value
  )

// Root project
lazy val root = (project in file("."))
  .settings(
    name := "register"
  )
  .aggregate(common.jvm, server, serverIt, app, tmCheck)
  .dependsOn(server)
