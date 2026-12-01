package dev.fenbi.idea;

import com.google.gson.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class Jsons {
  static final JsonNull NIL = JsonNull.INSTANCE;
  static final Gson GSON = new Gson();

  static int clamp(int value, int min, int max) {
    return Math.min(max, Math.max(min, value));
  }

  static JsonElement json(Object value) {
    return value instanceof JsonElement element ? element : GSON.toJsonTree(value);
  }

  static JsonObject obj(Object... fields) {
    var result = new JsonObject();
    for (int index = 0; index < fields.length; index += 2)
      if (fields[index + 1] != null && fields[index + 1] != NIL)
        result.add(fields[index].toString(), json(fields[index + 1]));
    return result;
  }

  static JsonElement at(JsonElement node, String... path) {
    for (String key : path) {
      if (node == null || !node.isJsonObject()) return NIL;
      node = node.getAsJsonObject().get(key);
    }
    return node == null ? NIL : node;
  }

  static JsonObject object(JsonElement node) {
    return node != null && node.isJsonObject() ? node.getAsJsonObject() : obj();
  }

  static JsonArray array(JsonElement node, String... path) {
    var value = at(node, path);
    return value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
  }

  static String text(JsonElement node, String... path) {
    var value = at(node, path);
    return value.isJsonPrimitive() ? value.getAsString() : "";
  }

  static int number(JsonElement node, int fallback, String... path) {
    try {
      return Integer.parseInt(text(node, path));
    } catch (NumberFormatException ignored) {
      return fallback;
    }
  }

  static boolean flag(JsonElement node, String... path) {
    return "true".equals(text(node, path));
  }

  static String first(JsonElement node, String... keys) {
    for (String key : keys) {
      String value = text(node, key);
      if (!value.isBlank()) return value;
    }
    return "";
  }

  static String need(JsonElement node, String key) {
    String result = text(node, key);
    if (result.isBlank()) throw new IllegalArgumentException("缺少参数：" + key);
    return result;
  }

  static String enc(Object value) {
    return URLEncoder.encode(String.valueOf(value), StandardCharsets.UTF_8);
  }

  static String query(Object... fields) {
    var parts = new StringJoiner("&");
    for (int index = 0; index < fields.length; index += 2) {
      Object value = fields[index + 1];
      if (value != null && value != NIL && !value.toString().isEmpty())
        parts.add(
            enc(fields[index]) + "=" + enc(value instanceof JsonElement elem ? text(elem) : value));
    }
    return parts.toString();
  }

  static String hash(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception error) {
      throw new IllegalStateException(error);
    }
  }

  static List<JsonObject> records(JsonElement node, String... markers) {
    var found = new ArrayList<JsonObject>();
    collect(node, Set.of(markers), found);
    return found;
  }

  private static void collect(JsonElement node, Set<String> markers, List<JsonObject> found) {
    if (node == null) return;
    if (node.isJsonArray()) {
      node.getAsJsonArray().forEach(item -> collect(item, markers, found));
      return;
    }
    if (!node.isJsonObject()) return;
    var item = node.getAsJsonObject();
    if (markers.stream().anyMatch(item::has)) {
      found.add(item);
      return;
    }
    item.entrySet().stream()
        .filter(entry -> !Set.of("materials", "card", "pageInfo").contains(entry.getKey()))
        .forEach(entry -> collect(entry.getValue(), markers, found));
  }

  static List<String> ids(JsonElement node) {
    var unique = new LinkedHashSet<String>();
    ids(node, unique);
    return new ArrayList<>(unique);
  }

  private static void ids(JsonElement node, Set<String> result) {
    if (node == null || node.isJsonNull()) return;
    if (node.isJsonPrimitive()) {
      for (String value : text(node).split(",")) if (!value.isBlank()) result.add(value.trim());
    }
    if (node.isJsonArray()) node.getAsJsonArray().forEach(item -> ids(item, result));
    if (node.isJsonObject())
      for (String key :
          "questionIds ids globalIds questionId question_id globalId global_id id records rows items list result values questions data datas"
              .split(" ")) if (node.getAsJsonObject().has(key)) ids(at(node, key), result);
  }

  static int total(JsonElement node, int fallback) {
    if (!node.isJsonObject()) return fallback;
    for (String key : List.of("total", "totalCount", "count", "totalItem")) {
      int value = number(node, -1, key);
      if (value >= 0) return value;
    }
    for (String key : List.of("data", "datas", "result", "pagination", "pageInfo", "page")) {
      int value = total(at(node, key), -1);
      if (value >= 0) return value;
    }
    return fallback;
  }

  static List<Integer> choice(JsonElement value, boolean multiple) {
    var indexes = new ArrayList<Integer>();
    if (value.isJsonArray()) {
      for (var entry : value.getAsJsonArray()) indexes.addAll(choice(entry, false));
    } else {
      String input = text(value).trim();
      if (!input.isEmpty()) {
        String regex = multiple && input.matches("\\d{2,}") ? "" : "\\D+";
        for (String digit : input.split(regex))
          if (!digit.isEmpty()) indexes.add(Integer.parseInt(digit));
      }
    }
    Collections.sort(indexes);
    return indexes;
  }
}
