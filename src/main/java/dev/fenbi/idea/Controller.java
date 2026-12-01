package dev.fenbi.idea;

import static dev.fenbi.idea.Jsons.*;
import static dev.fenbi.idea.Remote.*;

import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.*;

interface Host {
  boolean signedIn();

  JsonObject settings();

  void saveSettings(JsonObject update);

  boolean shareResults();

  void open(URI uri);

  default boolean localPlayer(URI uri) {
    return false;
  }

  void editor(String command, JsonElement data);
}

final class Controller {
  final Catalog service;
  final Host host;
  private final String boardBase;
  private final Map<String, Boolean> submissions = new LinkedHashMap<>();

  Controller(Catalog service, Host host) {
    this(service, host, bundledBoardBase());
  }

  Controller(Catalog service, Host host, String boardBase) {
    this.service = service;
    this.host = host;
    this.boardBase = boardBase;
  }

  private static String bundledBoardBase() {
    try (var input = Controller.class.getResourceAsStream("board-endpoint.txt")) {
      return input == null ? "" : new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip();
    } catch (IOException unavailable) {
      return "";
    }
  }

  static JsonObject event(String command, Object data) {
    return obj("command", command, "data", data);
  }

  private String register(String id) {
    if (!submissions.containsKey(id) && submissions.size() >= 1000)
      submissions.remove(submissions.keySet().iterator().next());
    submissions.putIfAbsent(id, false);
    return id;
  }

  JsonArray dispatch(JsonObject message) {
    var events = new JsonArray();
    String command = text(message, "command");
    var raw = at(message, "postData");
    var params = object(raw);
    var token = at(params, "requestId");
    try {
      String category = Quiz.category(text(params, "category"));
      String course = category.equals("zhyynl") ? "sydw" : category;
      switch (command) {
        case "pageInit" -> {
          category = Quiz.category(text(params, "categoryId"));
          events.add(event("setting", host.settings()));
          var init = service.init(category, host.signedIn());
          events.add(event("init", init));
          events.add(event("pageCache", at(init, "cacheResult")));
        }
        case "changeCategory" -> {
          category = Quiz.category(text(params, "categoryId"));
          if (host.signedIn())
            service.call(
                "PUT",
                Quiz.userQuiz(
                    "courseSetChange",
                    query("courseSetPrefix", category.equals("syzc") ? "sydw" : category)
                        + "&"
                        + OLD),
                obj());
        }
        case "history" -> {
          var records =
              host.signedIn()
                  ? array(
                      service.get(
                          Quiz.api(course)
                              + "/category-exercises?"
                              + query(
                                  "cursor",
                                  0,
                                  "count",
                                  clamp(number(params, 15, "count"), 1, 500),
                                  "categoryId",
                                  number(params, 4, "categoryId"))
                              + "&"
                              + OLD),
                      "datas")
                  : new JsonArray();
          events.add(event("history", records));
        }
        case "getQuestion", "getSmartQuestion", "getQuickQuestion", "getRealQuestion" ->
            events.add(event("getQuestion", service.load(command, category, params)));
        case "answer" -> service.answer(category, params, flag(message, "inc"));
        case "getSolution", "submit" -> {
          boolean submit = command.equals("submit");
          var data = service.solution(category, params, submit);
          if (submit && !Quiz.essay(category) && host.shareResults()) {
            data.addProperty(
                "leaderboardSubmissionId",
                register(hash(category + ":" + need(params, "combineKey"))));
            data.addProperty("leaderboardCompletedAt", Instant.now().toString());
          }
          events.add(event("solution", data));
        }
        case "getUserTemplateInfo" ->
            events.add(
                event(
                    "templateInfo",
                    at(service.get(Quiz.userQuiz("getUserTemplateInfo", NOW)), "data")));
        case "changeQuestionCount" -> {
          int count = number(params, 0, "questionCount");
          if (count < 1 || count > 100) throw new IOException("请选择有效的题量");
          var info = at(service.get(Quiz.userQuiz("getUserQuestionInfo", OLD)), "data");
          service.call(
              "POST",
              Quiz.userQuiz(
                  "updateUserQuestionInfo",
                  query(
                          "questionCount",
                          count,
                          "sheetType",
                          at(info, "sheetType"),
                          "yearScope",
                          at(info, "yearScope"),
                          "correctRatioLow",
                          at(info, "correctRatioLow"),
                          "correctRatioHigh",
                          at(info, "correctRatioHigh"))
                      + "&"
                      + OLD),
              obj());
          events.add(event("message", obj("message", "修改成功")));
        }
        case "getPaperCatalog" ->
            events.add(event("paperCatalog", service.papers(category, params)));
        case "getShenlunPaper" -> events.add(event("shenlunPaper", service.essayPaper(params)));
        case "getSydwmsInterviewDetail" ->
            events.add(event("sydwmsInterviewDetail", service.interview(category, params)));
        case "getErrorKeypointTree", "getCollectionTree" -> {
          boolean collection = command.equals("getCollectionTree");
          events.add(
              event(
                  collection ? "collectionTree" : "errorKeypointTree",
                  service.get(
                      Quiz.api(category)
                          + "/"
                          + (collection ? "collects" : "errors")
                          + "/keypoint-tree?timeRange=0&order=desc&"
                          + NOW)));
        }
        case "getErrorPracticeQuestion",
            "getCollectionPracticeQuestion",
            "getErrorPracticeSolution" -> {
          boolean review = command.equals("getErrorPracticeSolution"),
              collection = command.equals("getCollectionPracticeQuestion");
          var data = service.practice(category, params, collection, review);
          if (!review && host.shareResults())
            data.addProperty(
                "leaderboardSubmissionId", register(hash(UUID.randomUUID().toString())));
          events.add(
              event(
                  review
                      ? "errorPracticeSolution"
                      : collection ? "collectionPracticeQuestion" : "errorPracticeQuestion",
                  data));
        }
        case "gradePractice" -> {
          var result = service.grade(params);
          if (host.shareResults())
            result.addProperty(
                "leaderboardSubmissionId", register(hash(need(params, "practiceSession"))));
          events.add(event("practiceGraded", result));
          if (result.has("cleanupWarning"))
            events.add(event("message", obj("message", text(result, "cleanupWarning"))));
        }
        case "removeErrorQuestions" -> {
          for (String id : ids(at(params, "questionIds")))
            service.call("DELETE", Quiz.api(category) + "/errors/" + enc(id) + "?" + NOW, null);
        }
        case "setQuestionCollection" -> {
          String route = Quiz.category(need(params, "routecs")), id = need(params, "questionKey");
          boolean collect = flag(params, "collected"), profile = flag(params, "profileId");
          if (profile && !id.matches("\\d+")) throw new IOException("缺少收藏题目 ID");
          String url =
              profile
                  ? Quiz.api(route) + "/collects/" + id + "?" + NOW
                  : TIKU
                      + "/combine/collect/"
                      + (collect ? "collect" : "uncollect")
                      + "?"
                      + query("questionKey", id, "routecs", route)
                      + "&"
                      + NOW;
          var res =
              service.call(collect ? "POST" : "DELETE", url, collect && !profile ? obj() : null);
          if ((!profile || res.isJsonObject()) && number(res, -1, "code") < 0)
            throw new IOException("收藏接口返回异常");
          events.add(event("questionCollectionResult", params));
        }
        case "updateSettings" -> {
          host.saveSettings(params);
          events.add(event("setting", host.settings()));
          events.add(event("settingsUpdated", obj("message", "设置已保存")));
        }
        case "jumpFenbi" ->
            host.open(
                URI.create(
                    "https://www.fenbi.com/spa/tiku/report/exam/solution/"
                        + category
                        + "/"
                        + category
                        + "/"
                        + enc(need(params, "exerciseId"))
                        + "/2"));
        case "openInBrowser" -> {
          URI uri = URI.create(need(params, "url"));
          if ((!"https".equals(uri.getScheme()) && !host.localPlayer(uri))
              || uri.getHost() == null
              || uri.getUserInfo() != null) throw new IOException("只支持 HTTPS 链接");
          host.open(uri);
        }
        case "getLeaderboard" -> {
          String sort = "winRate".equals(text(params, "sort")) ? "winRate" : "quantity";
          String user = "";
          if (host.shareResults() && host.signedIn())
            try {
              user = text(profile(), "userId");
            } catch (Exception ignored) {
            }
          var data =
              object(
                  board(
                      "GET",
                      "/leaderboard?"
                          + query(
                              "sort",
                              sort,
                              "page",
                              Math.max(1, number(params, 1, "page")),
                              "pageSize",
                              50,
                              "userId",
                              user),
                      null));
          data.add("requestId", token);
          events.add(event("leaderboard", data));
        }
        case "reportLeaderboardResult" -> {
          String id = need(params, "submissionId");
          if (!host.shareResults() || !submissions.containsKey(id)) break;
          if (!submissions.get(id)) {
            int count = number(params, -1, "questionCount"),
                correct = number(params, -1, "correctCount");
            if (count <= 0 || correct < 0 || correct > count) throw new IOException("成绩数据无效");
            var profile = profile();
            profile.addProperty("submissionId", id);
            profile.addProperty(
                "completedAt", Instant.parse(need(params, "completedAt")).toString());
            profile.addProperty("questionCount", count);
            profile.addProperty("correctCount", correct);
            profile.addProperty("winRate", (double) correct / count);
            board("POST", "/results", profile);
            submissions.put(id, true);
          }
          events.add(event("leaderboardReport", obj("submissionId", id, "status", "success")));
        }
        case "openEditorPractice", "updateEditorPractice", "closeEditorPractice" ->
            host.editor(command, raw);
        case "sidebarShortcutContext" -> {}
        default -> throw new IOException("不支持的操作");
      }
    } catch (Exception failure) {
      String reason = failure.getMessage();
      if (reason == null || reason.isBlank()) reason = "操作失败，请稍后重试";
      var err = obj("message", reason, "requestId", token);
      switch (command) {
        case "getPaperCatalog" -> events.add(event("paperCatalogError", err));
        case "getShenlunPaper" -> events.add(event("shenlunPaper", err));
        case "getLeaderboard" -> events.add(event("leaderboardError", err));
        case "reportLeaderboardResult" -> {
          err.addProperty("status", "error");
          err.add("submissionId", at(params, "submissionId"));
          events.add(event("leaderboardReport", err));
        }
        case "setQuestionCollection" -> {
          var result = params.deepCopy();
          result.addProperty("error", reason);
          events.add(event("questionCollectionResult", result));
        }
        default -> events.add(event("message", err));
      }
    }
    return events;
  }

  private JsonObject profile() throws Exception {
    var result = service.get(LOGIN + "/api/users/info?" + OLD);
    var profile = at(result, "data").isJsonObject() ? at(result, "data") : result;
    String id = first(profile, "id", "userId"), name = need(profile, "nickname").trim();
    if (id.isBlank() || name.isBlank()) throw new IOException("未能取得粉笔昵称");
    return obj("userId", hash("fenbi:" + id), "nickname", name);
  }

  private JsonElement board(String method, String path, Object body) throws Exception {
    try {
      if (boardBase.isEmpty()) throw new IOException();
      var response = service.transport.call(method, boardBase + path, body, false);
      if (number(response, -1, "code") == 0) return at(response, "data");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    } catch (Exception unavailable) {
      throw new IOException("排行榜暂时不可用，请稍后重试");
    }
    throw new IOException("排行榜暂时不可用，请稍后重试");
  }
}
