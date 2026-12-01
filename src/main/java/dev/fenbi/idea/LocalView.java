package dev.fenbi.idea;

import static dev.fenbi.idea.Jsons.*;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

final class LocalView implements AutoCloseable {
  final String origin, base, path;
  private final HttpServer server;
  private final ExecutorService workers = Executors.newFixedThreadPool(6, task -> {
    var worker = new Thread(task, "Fenbi local view");
    worker.setDaemon(true);
    return worker;
  });
  private final Controller controller;
  private final Media media;
  private final Remote remote;

  LocalView(Host host, Remote remote, Transport transport) throws IOException {
    this.remote = remote;
    server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 8);
    origin = "http://127.0.0.1:" + server.getAddress().getPort();
    path = "/" + UUID.randomUUID() + "/";
    base = origin + path;
    media = new Media(remote, base);
    controller = new Controller(new Catalog(transport, media::playlistUrl), host);
    server.createContext("/", this::handle);
    server.setExecutor(workers);
    server.start();
  }

  private void handle(HttpExchange exchange) {
    try {
      String uri = exchange.getRequestURI().getRawPath(), method = exchange.getRequestMethod();
      var headers = exchange.getResponseHeaders();
      headers.set("Referrer-Policy", "no-referrer");
      headers.set("X-Content-Type-Options", "nosniff");
      headers.set("Cache-Control", "no-store");
      headers.set("Cross-Origin-Resource-Policy", "same-origin");
      headers.set(
          "Content-Security-Policy",
          "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src https:"
              + " data: blob:; font-src data:; connect-src 'self' https://*.fbstatic.cn"
              + " https://*.fenbi.com; media-src 'self' blob: https:; worker-src blob:; frame-src"
              + " 'none'; frame-ancestors 'none'; form-action 'none'; base-uri 'none'");
      if (!("127.0.0.1:" + server.getAddress().getPort())
              .equals(exchange.getRequestHeaders().getFirst("Host"))
          || !uri.startsWith(path)) {
        exchange.sendResponseHeaders(404, -1);
        return;
      }
      String resource = uri.substring(path.length());
      if (resource.equals("command")) {
        if (!method.equals("POST")
            || !origin.equals(exchange.getRequestHeaders().getFirst("Origin"))
            || !"1".equals(exchange.getRequestHeaders().getFirst("X-Fenbi-UI"))) {
          exchange.sendResponseHeaders(403, -1);
          return;
        }
        byte[] body = exchange.getRequestBody().readNBytes(2 * 1024 * 1024 + 1);
        if (body.length > 2 * 1024 * 1024) {
          exchange.sendResponseHeaders(413, -1);
          return;
        }
        var message =
            JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray events;
        synchronized (controller) {
          events = controller.dispatch(message);
        }
        send(
            exchange,
            200,
            "application/json;charset=UTF-8",
            GSON.toJson(events).getBytes(StandardCharsets.UTF_8));
        return;
      }
      if (!method.equals("GET")) {
        exchange.sendResponseHeaders(405, -1);
        return;
      }
      if (resource.startsWith("media/")) {
        media.serve(exchange, resource.substring(6));
        return;
      }
      if (resource.isEmpty()) resource = "index.html";
      if (!Set.of("index.html", "bridge.js", "main.js", "hls.min.js", "player.html", "player.js")
          .contains(resource)) {
        exchange.sendResponseHeaders(404, -1);
        return;
      }
      try (var asset = LocalView.class.getResourceAsStream("/web/" + resource)) {
        if (asset == null) {
          exchange.sendResponseHeaders(404, -1);
          return;
        }
        send(
            exchange,
            200,
            resource.endsWith(".js")
                ? "application/javascript;charset=UTF-8"
                : "text/html;charset=UTF-8",
            asset.readAllBytes());
      }
    } catch (Exception ignored) {
      try {
        exchange.sendResponseHeaders(502, -1);
      } catch (IOException closed) {
      }
    } finally {
      exchange.close();
    }
  }

  static void send(HttpExchange exchange, int status, String type, byte[] bytes)
      throws IOException {
    exchange.getResponseHeaders().set("Content-Type", type);
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
  }

  public void close() {
    server.stop(0);
    workers.shutdownNow();
    remote.close();
  }
}
