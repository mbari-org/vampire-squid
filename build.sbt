import java.net.URI
import Dependencies.*

onChangedBuildSource := ReloadOnSourceChanges

javacOptions ++= Seq("-target", "25", "-source", "25")
licenses          := Seq("Apache-2.0" -> url("http://www.apache.org/licenses/LICENSE-2.0"))
scalaVersion      := "3.10.1"
organization      := "org.mbari"
organizationName  := "Monterey Bay Aquarium Research Institute"
startYear         := Some(2021)
versionScheme     := Some("semver-spec")
semanticdbEnabled := true
semanticdbVersion := scalafixSemanticdb.revision
scalacOptions ++= Seq(
    "-deprecation",    // Emit warning and location for usages of deprecated APIs.
    "-encoding",
    "UTF-8",           // yes, this is 2 args. Specify character encoding used by source files.
    "-explain",        // Explain errors in more detail.
    "-feature",        // Emit warning and location for usages of features that should be imported explicitly.
    "-language:existentials",
    "-language:higherKinds",
    "-language:implicitConversions",
    "-language:postfixOps",
    "-unchecked",
    "-Vprofile",
    "-Wunused:imports" // Warn if an import selector is not referenced.
)

Test / fork              := true
Test / parallelExecution := false
Test / testOptions ++= Seq(
    Tests.Argument(TestFrameworks.MUnit, "-b"),
    Tests.Argument(TestFrameworks.MUnit, "--log=debug")
)
Test / javaOptions ++= Seq(
    "-Duser.timeszone=UTC"
)

lazy val vampireSquid = (project in file("vampire-squid"))
    .enablePlugins(
        AutomateHeaderPlugin,
        GitBranchPrompt,
        GitVersioning,
        JavaAppPackaging
    )
    .settings(
        Seq(
            name                      := "vampire-squid",
            // sbt 2 moves output to target/out/jvm/scala-<version>/<project>/. Keep `sbt stage`
            // writing to annosaurus/target/universal/stage, which the Dockerfile and docs expect.
            Universal / UniversalPlugin.autoImport.stagingDirectory := baseDirectory.value / "target" / "universal" / "stage",
            // https://stackoverflow.com/questions/22772812/using-sbt-native-packager-how-can-i-simply-prepend-a-directory-to-my-bash-scrip
            bashScriptExtraDefines ++= Seq(
                """addJava "-Dconfig.file=${app_home}/../conf/application.conf"""",
                """addJava "-Dlogback.configurationFile=${app_home}/../conf/logback.xml"""",
                """addJava "-Djava.util.logging.config.file=${app_home}/../conf/logging.properties""""
            ),
            batScriptExtraDefines ++= Seq(
                """call :add_java "-Dconfig.file=%APP_HOME%\conf\application.conf"""",
                """call :add_java "-Dlogback.configurationFile=%APP_HOME%\conf\logback.xml"""",
                """call :add_java "-Djava.util.logging.config.file=%APP_HOME%\conf\logging.properties""""
            ),
            git.gitTagToVersionNumber := { (gitTag: String) =>
                if (gitTag.matches("[0-9]+\\..*")) Some(gitTag)
                else None
            },
            git.useGitDescribe        := true,
            // licenses += ("Apache-2.0", URI.create("https://www.apache.org/licenses/LICENSE-2.0.txt").toURL),
            libraryDependencies ++= Seq(
                flywayCore,
                flywayPostgres,
                flywaySqlserver,
                hibernateCore,
                hibernateEnvers,
                hibernateHikari,
                javaJwt,
                logbackClassic,
                slf4jSystem,
                mssqlJdbc,
                munit           % Test,
                oracleJdbc,
                postgresql,
                scalatest       % Test,
                tapirCirce,
                tapirPrometheus,
                tapirServerStub % Test,
                tapirSttpCirce,
                tapirSwagger,
                tapirVertex,
                typesafeConfig
            )
        )
    )

lazy val integrationTests = (project in file("it"))
    .dependsOn(vampireSquid)
    .enablePlugins(
        AutomateHeaderPlugin
    )
    .settings(
        libraryDependencies ++= Seq(
            munit,
            scalatest,
            tapirServerStub,
            testcontainersCore
        )
        // licenses += ("Apache-2.0", URI.create("https://www.apache.org/licenses/LICENSE-2.0.txt").toURL)
    )

// lazy val itOracle = (project in file("it-oracle"))
//   .dependsOn(integrationTests)
//   .settings(
//     libraryDependencies ++= Seq(
//         testcontainersOracle
//     )
//   )

lazy val itPostgres = (project in file("it-postgres"))
    .dependsOn(integrationTests)
    .enablePlugins(
        AutomateHeaderPlugin
    )
    .settings(
        libraryDependencies ++= Seq(
            testcontainersPostgres
        )
        // licenses += ("Apache-2.0", URI.create("https://www.apache.org/licenses/LICENSE-2.0.txt").toURL),
    )

lazy val itSqlserver = (project in file("it-sqlserver"))
    .dependsOn(integrationTests)
    .enablePlugins(
        AutomateHeaderPlugin
    )
    .settings(
        libraryDependencies ++= Seq(
            testcontainersSqlserver
        )
        // licenses += ("Apache-2.0", URI.create("https://www.apache.org/licenses/LICENSE-2.0.txt").toURL),
    )
