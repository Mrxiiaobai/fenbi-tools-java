package dev.fenbi.idea;

import static dev.fenbi.idea.Jsons.*;
import static dev.fenbi.idea.Remote.*;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;

class Quiz {
  final Transport transport;
  final Map<String, Set<String>> failedAnswers = new HashMap<>();
  static final Set<String> CATEGORIES =
      Set.of("xingce", "shenlun", "gazj", "syzc", "sydw", "zhyynl", "sydwms", "gwyms");

  Quiz(Transport transport) {
    this.transport = transport;
  }

  static String category(String value) {
    if (value.isEmpty()) return "xingce";
    if (!CATEGORIES.contains(value)) throw new IllegalArgumentException("不支持的科目");
    return value;
  }

  static boolean essay(String category) {
    return Set.of("shenlun", "zhyynl", "sydwms", "gwyms").contains(category);
  }

  static String api(String category) {
    return TIKU + "/api/" + category(category);
  }

  JsonElement call(String method, String url, Object body) throws Exception {
    return transport.call(method, url, body, true);
  }

  JsonElement get(String url) throws Exception {
    return call("GET", url, null);
  }

  JsonElement optional(String url) {
    try {
      return get(url);
    } catch (Exception ignored) {
      return NIL;
    }
  }

  static String add(String url, String suffix) {
    return url + (url.contains("?") ? "&" : "?") + suffix;
  }

  static String userQuiz(String action, String suffix) {
    return TIKU + "/activity/userquiz/" + action + "?" + suffix;
  }

  static String selector(String category, String key) {
    return query("key", key, "routecs", category) + "&" + COMB;
  }

  static String exercise(String action) {
    return TIKU + "/combine/exercise/" + action + "?";
  }

  JsonObject init(String category, boolean signedIn) throws Exception {
    JsonObject init =
        obj(
            "categoryId",
            category,
            "favoriteQuizLocationName",
            "",
            "favoriteQuizCoursePrefixes",
            List.of(),
            "menu",
            List.of(),
            "cacheResult",
            obj());
    if (!signedIn) return init;
    String prefix = category.equals("zhyynl") ? "sydw" : category;
    String menuPath =
        switch (category) {
          case "shenlun" -> "/pdpg/categories?" + OLD;
          case "zhyynl" -> "/etRuleQuestion/categories?" + OLD;
          case "sydwms", "gwyms" -> "/categories?filter=giant&" + NOW;
          default -> "/categories?filter=keypoint&" + OLD;
        };
    init.add("menu", get(api(category) + menuPath));
    init.add("cacheResult", get(api(prefix) + "/category-exercises-unfinished?" + OLD));
    String fav = Set.of("syzc", "sydw", "zhyynl", "sydwms").contains(category) ? "sydw" : "xingce";
    JsonElement result =
        optional(userQuiz("getCourseSetFavoriteQuiz", "courseSetPrefix=" + fav + "&" + NOW));
    JsonElement info = at(result, "data").isJsonObject() ? at(result, "data") : result;
    String quiz = text(info, "currentQuizVO", "quizId");
    var prefixes = new LinkedHashSet<String>();
    for (var item : array(info, "courseVOList")) prefixes.add(text(item, "prefix"));
    if (quiz.equals("1231")) prefixes.add("gazj");
    for (var item : array(info, "favoriteQuizVO"))
      if (text(item, "id").equals(quiz)) init.add("favoriteQuizLocationName", at(item, "name"));
    init.add("favoriteQuizCoursePrefixes", json(prefixes));
    return init;
  }

  JsonObject staticDoc(JsonElement envelope, String category, String extra, boolean paper)
      throws Exception {
    JsonElement source = at(envelope, "data", "staticUrl");
    Exception last = new IOException("未取得可访问的内容地址，请检查登录或会员权限");
    for (var entry : array(source, "urls"))
      try {
        var uri = contentUri(text(entry));
        String url = uri.toASCIIString();
        if (!paper || number(source, 0, "type") == 1)
          url = add(url, "routecs=" + category + "&type=1" + (paper ? "&" + extra : "&" + COMB));
        var doc = get(url);
        if (!doc.isJsonObject()
            || !(at(doc, "questions").isJsonArray() || at(doc, "solutions").isJsonArray()))
          throw new IOException("内容中没有题目");
        return object(doc);
      } catch (Exception error) {
        last = error;
      }
    throw last;
  }

  JsonObject load(String mode, String category, JsonObject params) throws Exception {
    String key = text(params, "combineKey");
    JsonElement difficulty = NIL;
    int scope = number(params, 0, "yearScope");
    if (scope != 5 && scope != 10) scope = 0;
    if (mode.equals("getSmartQuestion"))
      call("POST", userQuiz("updateUserTemplateInfo", "yearScope=" + scope + "&" + NOW), obj());
    if (key.isBlank()) {
      String form =
          switch (mode) {
            case "getRealQuestion" ->
                query("type", 1, "exerciseTimeMode", 2, "paperId", need(params, "paperId"));
            case "getSmartQuestion" -> query("type", 2, "exerciseTimeMode", 2, "yearScope", scope);
            case "getQuickQuestion" -> query("type", 3, "exerciseTimeMode", 2);
            default -> {
              var info = at(get(userQuiz("getUserQuestionInfo", OLD)), "data");
              yield query(
                  "type",
                  3,
                  "exerciseTimeMode",
                  2,
                  "keypointId",
                  need(params, "id"),
                  "limit",
                  essay(category) ? 1 : number(info, 15, "questionCount"),
                  "yearScope",
                  at(info, "yearScope"),
                  "correctRatioLow",
                  at(info, "correctRatioLow"),
                  "correctRatioHigh",
                  at(info, "correctRatioHigh"));
            }
          };
      var result =
          call(
              "FORM",
              api(category) + "/exercises?" + (mode.equals("getSmartQuestion") ? NOW : OLD),
              form);
      key = need(result, "key");
      difficulty = at(result, "sheet", "difficulty");
    }
    var envelope = get(exercise("getExercise") + "format=html&" + selector(category, key));
    var doc = staticDoc(envelope, category, "", false);
    enrich(doc, at(envelope, "data"), category, "questions");
    doc.addProperty("combineKey", key);
    doc.addProperty("combinKey", key);
    doc.add("exerciseId", at(envelope, "data", "ancientExerciseId", "id"));
    doc.add(
        "difficulty", difficulty == NIL ? at(envelope, "data", "sheet", "difficulty") : difficulty);
    return doc;
  }

  void enrich(JsonObject doc, JsonElement data, String category, String list) throws Exception {
    var materials = array(doc, "materials");
    var byKey = new HashMap<String, JsonElement>();
    for (var material : materials) byKey.put(text(material, "globalId"), material);
    var nodes = new ArrayList<JsonElement>();
    for (var chapter : array(doc, "card", "children"))
      array(chapter, "children").forEach(nodes::add);
    var seen = new HashSet<String>();
    var aligned = new JsonArray();
    var items = array(doc, list);
    JsonElement meta = NIL;
    String requestKey = text(data, "switchVO", "requestKey");
    if (list.equals("solutions") && !essay(category) && !requestKey.isBlank())
      meta =
          at(
              optional(
                  TIKU
                      + "/combine/question/getMeta?"
                      + query("requestKey", requestKey, "routecs", category)
                      + "&"
                      + NOW),
              "data");
    for (int index = 0; index < items.size(); index++) {
      var item = object(items.get(index));
      var keys = index < nodes.size() ? array(nodes.get(index), "materialKeys") : new JsonArray();
      if (keys.isEmpty()) keys = array(item, "materialKeys");
      var parts = new ArrayList<JsonElement>();
      for (var id : keys) {
        var material = byKey.get(text(id));
        if (material != null) parts.add(material);
      }
      if (parts.isEmpty())
        for (var idx : array(item, "materialIndexes")) {
          int offset = number(idx, -1);
          if (offset >= 0 && offset < materials.size()) parts.add(materials.get(offset));
        }
      StringJoiner content = new StringJoiner("<br>");
      for (var part : parts)
        if (!text(part, "content").isEmpty()) content.add(text(part, "content"));
      if (text(item, "materialContent").isEmpty() && content.length() > 0)
        item.addProperty("materialContent", content.toString());
      aligned.add(
          !parts.isEmpty()
                  && seen.add(
                      text(parts.get(0), "globalId") + ":" + text(parts.get(0), "content"))
              ? parts.get(0)
              : NIL);
      String id = text(item, "globalId");
      var answer = at(data, "userAnswers", id);
      if (at(answer, "answer") != NIL) item.add("userAnswer", at(answer, "answer"));
      if (at(answer, "time") != NIL) item.add("answerTime", at(answer, "time"));
      if (at(meta, id) != NIL) item.add("meta", at(meta, id));
    }
    doc.add("materials", aligned);
    collections(items, at(data, "switchVO"), category);
  }

  void collections(JsonArray items, JsonElement settings, String category) {
    boolean unsupported =
        at(settings, "flags").isJsonArray() && !ids(at(settings, "flags")).contains("collect");
    String request = text(settings, "requestKey");
    JsonElement collected =
        unsupported || request.isBlank()
            ? NIL
            : at(
                optional(
                    TIKU
                        + "/combine/collect/getCollect?"
                        + query("requestKey", request, "routecs", category)
                        + "&"
                        + NOW),
                "data",
                "ids");
    if (!unsupported && !collected.isJsonArray()) return;
    var values = new HashSet<>(ids(collected));
    for (var item : items)
      object(item)
          .addProperty(
              "collectionState",
              unsupported
                  ? "unsupported"
                  : values.contains(text(item, "globalId")) ? "collected" : "notCollected");
  }

  void answer(String category, JsonObject params, boolean save) throws Exception {
    String id = first(params, "globalId", "id"), key = text(params, "combineKey");
    long now = System.currentTimeMillis();
    int seconds = Math.max(0, number(params, 0, "time"));
    if (!params.has("time"))
      try {
        seconds = (int) Math.max(0, (now - Long.parseLong(text(params, "startTime"))) / 1000);
      } catch (NumberFormatException ignored) {
      }
    if (save) {
      need(params, "combineKey");
      need(params, "globalId");
      var answer =
          essay(category)
              ? obj("type", 204, "answer", text(params, "answer"))
              : obj("type", 201, "choice", text(params, "answer"));
      try {
        call(
            "POST",
            exercise("incrUpdate") + selector(category, key),
            List.of(obj("answer", answer, "key", id, "time", seconds)));
        if (failedAnswers.containsKey(key)) failedAnswers.get(key).remove(id);
      } catch (Exception error) {
        failedAnswers.computeIfAbsent(key, unused -> new HashSet<>()).add(id);
        throw error;
      }
    }
    if (!id.isBlank())
      try {
        call(
            "POST",
            TIKU + "/activity/report/studyTime?" + COMB,
            List.of(
                obj(
                    "exerciseId",
                    at(params, "exerciseId") == NIL ? 0 : at(params, "exerciseId"),
                    "questionId",
                    Long.parseLong(id.matches("\\d+") ? id : first(params, "id")),
                    "startTime",
                    now - seconds * 1000L,
                    "studyTime",
                    seconds * 1000L,
                    "subType",
                    1,
                    "tikuPrefix",
                    category)));
      } catch (Exception ignored) {
      }
  }

  JsonObject solution(String category, JsonObject params, boolean submit) throws Exception {
    String key = need(params, "combineKey");
    if (submit) {
      if (!failedAnswers.getOrDefault(key, Set.of()).isEmpty())
        throw new IOException("有答案未保存，请重新选择或保存后再交卷");
      var result = call("POST", exercise("submit") + selector(category, key), obj());
      if (text(result, "msg").equals("needPayment")) throw new IOException("此功能需要粉笔会员，请在官网查看权限");
    }
    var envelope = get(exercise("getSolution") + "format=html&" + selector(category, key));
    var doc = staticDoc(envelope, category, "", false);
    enrich(doc, at(envelope, "data"), category, "solutions");
    int correct = 0;
    for (var item : array(doc, "solutions")) {
      boolean multiple = number(item, 1, "type") == 2;
      var actual = choice(at(item, "userAnswer", "choice"), multiple);
      if (!actual.isEmpty() && actual.equals(choice(at(item, "correctAnswer", "choice"), multiple)))
        correct++;
    }
    int answered = 0;
    for (var item : array(doc, "solutions"))
      if (!choice(at(item, "userAnswer", "choice"), number(item, 1, "type") == 2).isEmpty())
        answered++;
    doc.addProperty("answeredCount", answered);
    doc.addProperty("questionCount", array(doc, "solutions").size());
    doc.addProperty("correctCount", correct);
    for (String field : List.of("totalTime", "difficulty"))
      if (params.has(field)) doc.add(field, params.get(field));
    var report =
        optional(
            exercise("getReport")
                + "format=html&no_toast&"
                + query("key", key, "routecs", category)
                + "&"
                + NOW);
    for (var sub : array(report, "data", "subReports")) {
      if (number(sub, -1, "type") == 0 && at(sub, "difficulty") != NIL)
        doc.add("difficulty", at(sub, "difficulty"));
      if (number(sub, -1, "type") == 1) {
        int elapsed = 0;
        for (var course : array(sub, "courseReports"))
          elapsed += number(course, 0, "courseStat", "elapseTime");
        doc.addProperty("totalTime", elapsed);
      }
    }
    return doc;
  }
}
