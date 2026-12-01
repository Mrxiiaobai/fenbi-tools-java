package dev.fenbi.idea;

import static dev.fenbi.idea.Jsons.*;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

interface Transport {
  JsonElement call(String method, String url, Object body, boolean fenbi) throws Exception;
}

final class Remote implements Transport, AutoCloseable {
  static final String TIKU = "https://tiku.fenbi.com",
      KE = "https://ke.fenbi.com",
      LOGIN = "https://login.fenbi.com";
  static final String OLD = "app=web&kav=100&av=121&hav=100&version=3.0.0.0",
      NOW = "app=web&kav=125&av=127&hav=125&version=3.0.0.0",
      COMB = "kav=121&av=121&hav=121&app=web",
      VIDEO = "kav=100&av=100&hav=100&app=web";
  static final Set<String> ACCOUNT_HOSTS =
      Set.of("login.fenbi.com", "ke.fenbi.com", "tiku.fenbi.com", "live.fenbi.com");
  private final ExecutorService workers = Executors.newCachedThreadPool(task -> {
    var worker = new Thread(task, "Fenbi HTTP");
    worker.setDaemon(true);
    return worker;
  });
  final HttpClient client =
      HttpClient.newBuilder()
          .executor(workers)
          .connectTimeout(Duration.ofSeconds(8))
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();
  final Supplier<String> cookie;

  Remote(Supplier<String> cookie) {
    this.cookie = cookie;
  }

  static URI contentUri(String raw) {
    URI uri = URI.create(TIKU).resolve(raw);
    String host = uri.getHost();
    if (host == null
        || !(host.endsWith(".fenbi.com") || host.endsWith(".fbstatic.cn"))
        || uri.getUserInfo() != null
        || uri.getPort() != -1
        || !(Set.of("http", "https").contains(uri.getScheme())))
      throw new IllegalArgumentException("不受信任的粉笔内容地址");
    return URI.create(uri.toASCIIString().replaceFirst("^http:", "https:"));
  }

  @Override
  public JsonElement call(String method, String url, Object body, boolean fenbi) throws Exception {
    URI uri = fenbi ? contentUri(url) : URI.create(url);
    String payload = body == null ? "" : body instanceof String string ? string : GSON.toJson(body);
    var request =
        HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(15))
            .header("Accept", "application/json");
    if (fenbi && ACCOUNT_HOSTS.contains(uri.getHost())) {
      String secret = cookie.get();
      if (secret.isBlank()) throw new IOException("请先在「账号设置」中填写粉笔 Cookie");
      request.header("Cookie", secret);
    }
    boolean form = "FORM".equals(method);
    request
        .header(
            "Content-Type",
            form
                ? "application/x-www-form-urlencoded;charset=UTF-8"
                : "application/json;charset=UTF-8")
        .method(
            form ? "POST" : method,
            body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(payload));
    var response =
        client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    if (response.statusCode() / 100 != 2)
      throw new IOException(
          "请求失败：HTTP "
              + response.statusCode()
              + (response.statusCode() == 401 || response.statusCode() == 403
                  ? "，请检查登录或访问权限"
                  : ""));
    if (response.body().isBlank()) return NIL;
    JsonElement result;
    try {
      result = JsonParser.parseString(response.body());
    } catch (RuntimeException error) {
      throw new IOException("服务未返回有效数据，请检查登录状态");
    }
    if (number(result, 0, "code") < 0 && !text(result, "msg").equals("needPayment"))
      throw new IOException(
          Optional.of(first(result, "msg", "message"))
              .filter(value -> !value.isBlank())
              .orElse("粉笔服务拒绝了请求"));
    return result;
  }

  public void close() {
    workers.shutdownNow();
  }
}
