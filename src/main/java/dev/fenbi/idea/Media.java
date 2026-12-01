package dev.fenbi.idea;

import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.function.Function;
import java.util.regex.*;

final class Media {
  private final Remote remote;
  private final String base;
  private final Map<String, URI> registered = Collections.synchronizedMap(new LinkedHashMap<>());
  private static final Set<String> HOSTS =
      Set.of("live.fenbi.com", "hlsfiletxv5.fbstatic.cn", "vod.fbstatic.cn");
  private static final Pattern ATTRIBUTE = Pattern.compile("URI=\"([^\"]+)\"");

  Media(Remote remote, String base) {
    this.remote = remote;
    this.base = base;
  }

  static boolean allowed(URI uri) {
    return uri.getHost() != null
        && HOSTS.contains(uri.getHost())
        && uri.getPort() == -1
        && uri.getUserInfo() == null
        && "https".equals(uri.getScheme());
  }

  String register(String raw) {
    return register(raw, false);
  }

  String playlistUrl(String raw) {
    return register(raw, true);
  }

  private String register(String raw, boolean playlist) {
    try {
      URI uri = URI.create(raw);
      if (!allowed(uri)) return null;
      String key = Jsons.hash(raw) + (playlist || uri.getPath().endsWith(".m3u8") ? ".m3u8" : "");
      synchronized (registered) {
        if (registered.size() >= 8192 && !registered.containsKey(key))
          registered.remove(registered.keySet().iterator().next());
        registered.put(key, uri);
      }
      return base + "media/" + key;
    } catch (IllegalArgumentException ignored) {
      return null;
    }
  }

  static String playlist(String body, URI source, Function<String, String> register) {
    var result = new StringBuilder();
    Function<String, String> link =
        value -> {
          String next = register.apply(source.resolve(value).toASCIIString());
          return next == null ? "about:blank" : next;
        };
    for (String line : body.split("\\R")) {
      if (line.startsWith("#")) {
        var matcher = ATTRIBUTE.matcher(line);
        line =
            matcher.replaceAll(
                match -> Matcher.quoteReplacement("URI=\"" + link.apply(match.group(1)) + "\""));
      } else if (!line.isBlank()) line = link.apply(line.trim());
      result.append(line).append('\n');
    }
    return result.toString();
  }

  void serve(HttpExchange exchange, String key) throws Exception {
    URI uri = registered.get(key);
    if (uri == null) {
      exchange.sendResponseHeaders(404, -1);
      return;
    }
    for (int redirects = 0; redirects < 4; redirects++) {
      if (!allowed(uri)) throw new IOException("不支持的媒体地址");
      var builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).GET();
      String range = exchange.getRequestHeaders().getFirst("Range");
      if (range != null && range.matches("bytes=\\d*-\\d*")) builder.header("Range", range);
      if (uri.getHost().equals("live.fenbi.com")) {
        String cookie = remote.cookie.get();
        if (!cookie.isBlank()) builder.header("Cookie", cookie);
      }
      var response = remote.client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
      try (var input = new BufferedInputStream(response.body())) {
        int status = response.statusCode();
        if (status / 100 == 3) {
          uri = uri.resolve(response.headers().firstValue("Location").orElseThrow());
          continue;
        }
        if (status / 100 != 2) {
          exchange.sendResponseHeaders(status, -1);
          return;
        }
        input.mark(10);
        String prefix = new String(input.readNBytes(7), StandardCharsets.US_ASCII);
        input.reset();
        if (prefix.equals("#EXTM3U")) {
          byte[] bytes = input.readNBytes(2 * 1024 * 1024 + 1);
          if (bytes.length > 2 * 1024 * 1024) throw new IOException("播放列表过大");
          LocalView.send(
              exchange,
              200,
              "application/vnd.apple.mpegurl",
              playlist(new String(bytes, StandardCharsets.UTF_8), uri, this::register)
                  .getBytes(StandardCharsets.UTF_8));
        } else {
          exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
          response
              .headers()
              .firstValue("Content-Range")
              .ifPresent(value -> exchange.getResponseHeaders().set("Content-Range", value));
          exchange.sendResponseHeaders(
              status, response.headers().firstValueAsLong("Content-Length").orElse(0));
          input.transferTo(exchange.getResponseBody());
        }
        return;
      }
    }
    throw new IOException("重定向过多");
  }
}
