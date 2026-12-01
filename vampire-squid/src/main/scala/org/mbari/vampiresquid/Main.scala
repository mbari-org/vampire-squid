/*
 * Copyright 2021 Monterey Bay Aquarium Research Institute
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.mbari.vampiresquid

import io.vertx.core.http.HttpServerOptions
import io.vertx.core.{Vertx, VertxOptions}
import io.vertx.ext.web.Router
import org.mbari.vampiresquid.etc.jdk.Logging
import org.mbari.vampiresquid.etc.jdk.Logging.given
import sttp.tapir.server.vertx.VertxFutureServerInterpreter.VertxFutureToScalaFuture
import sttp.tapir.server.vertx.{VertxFutureServerInterpreter, VertxFutureServerOptions}

import scala.concurrent.Await
import scala.concurrent.duration.Duration

@main
def run(): Unit =

    System.setProperty("user.timezone", "UTC")
    val s =
        """
      | ____   ____                     .__                   _________            .__    .___
      | \   \ /   /____    _____ ______ |__|______   ____    /   _____/ ________ __|__| __| _/
      |  \   Y   /\__  \  /     \\____ \|  \_  __ \_/ __ \   \_____  \ / ____/  |  \  |/ __ | 
      |   \     /  / __ \|  Y Y  \  |_> >  ||  | \/\  ___/   /        < <_|  |  |  /  / /_/ | 
      |    \___/  (____  /__|_|  /   __/|__||__|    \___  > /_______  /\__   |____/|__\____ | 
      |                \/      \/|__|                   \/          \/    |__|             \/ """.stripMargin + s"  v${AppConfig.Version}"
    println(s)

    val log = Logging("org.mbari.vampiresquid.Main")
    log.atInfo.log(s"Starting ${AppConfig.Name} v${AppConfig.Version}")

    val serverOptions = VertxFutureServerOptions
        .customiseInterceptors
        .metricsInterceptor(Endpoints.prometheusMetrics.metricsInterceptor())
        .options

    val port = sys.env.get("HTTP_PORT").flatMap(_.toIntOption).getOrElse(8080)

    val vertx             = Vertx.vertx(new VertxOptions().setWorkerPoolSize(AppConfig.NumberOfVertxWorkers))
    val httpServerOptions = new HttpServerOptions().setCompressionSupported(true)
    val server            = vertx.createHttpServer(httpServerOptions)
    val router            = Router.router(vertx)

    // Log all requests at DEBUG, and log the time taken for each request at INFO. This
    // gives us visibility into all requests and their performance without overwhelming
    // the logs with INFO-level messages.
    val debugLogger = log.atDebug // Avoid object allocation
    val infoLogger  = log.atInfo  // Avoid object allocation
    router
        .route()
        .handler(ctx =>
            val start         = System.currentTimeMillis()
            val method        = ctx.request().method()
            val path          = ctx.request().uri()
            val remoteAddress =
                Option(ctx.request().getHeader("X-Real-IP")).getOrElse(ctx.request().remoteAddress().host())
            debugLogger.log(s"→ $method $path from $remoteAddress")
            ctx.addEndHandler(_ =>
                val dt = System.currentTimeMillis() - start
                infoLogger.log(s"← $method $path ${dt}ms from $remoteAddress")
            )
            ctx.next()
        )

    val interpreter = VertxFutureServerInterpreter(serverOptions)

    // For VertX, we need to separate the non-blocking endpoints from the blocking ones
    Endpoints
        .nonBlockingEndpoints
        .foreach(endpoint =>
            interpreter
                .route(endpoint)
                .apply(router)
        )

    Endpoints
        .blockingEndpoints
        .foreach(endpoint =>
            interpreter
                .blockingRoute(endpoint)
                .apply(router)
        )

    // Add our metrics endpoints
    interpreter.route(Endpoints.metricsEndpoint).apply(router)

    // Add our documentation endpoints
    Endpoints
        .docEndpoints
        .foreach(endpoint =>
            interpreter
                .route(endpoint)
                .apply(router)
        )

//    Endpoints
//        .all
//        .foreach(endpoint =>
//            VertxFutureServerInterpreter(serverOptions)
//                .route(endpoint)
//                .apply(router)
//        )

    router
        .getRoutes()
        .forEach(r => log.atInfo.log(f"Adding route: ${r.methods()}%8s ${r.getPath}%s"))

    // val program = for
    //     binding <- server.requestHandler(router).listen(port).asScala
    //     _       <- Future:
    //                    println(
    //                        s"Go to http://localhost:${binding.actualPort()}/docs to open SwaggerUI. Press ENTER key to exit."
    //                    )
    //                    StdIn.readLine()
    //     stop    <- binding.close().asScala
    // yield stop

    // program.onComplete(_ => vertx.close())

    val program = server.requestHandler(router).listen(port).asScala

    Await.result(program, Duration.Inf)
