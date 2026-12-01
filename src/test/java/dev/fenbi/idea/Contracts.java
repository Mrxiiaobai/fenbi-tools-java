package dev.fenbi.idea;

import static dev.fenbi.idea.Jsons.*;

import com.google.gson.*;
import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;

public final class Contracts {
  record Request(String method, String url, Object body, boolean account) {}

  static final class Fixture implements Transport, Host {
    final List<Request> calls = new ArrayList<>();
    boolean signed = true, share = true, failSave = false, failBoard = false;
    JsonElement answer = obj("type", 201, "choice", "0");

    public boolean signedIn() {
      return signed;
    }

    public JsonObject settings() {
      return obj("color", "#ffffff", "backgroundColor", "#21222b", "answerMode", "all");
    }

    public void saveSettings(JsonObject update) {}

    public boolean shareResults() {
      return share;
    }

    public void open(URI uri) {}

    public void editor(String command, JsonElement data) {}

    public JsonElement call(String method, String url, Object body, boolean account)
        throws Exception {
      calls.add(new Request(method, url, body, account));
      String path = URI.create(url).getPath();
      if (!account && failBoard) throw new java.io.IOException("connection failed at " + url);
      if (!account)
        return obj(
            "code",
            0,
            "data",
            url.contains("/leaderboard?")
                ? obj("entries", List.of(), "page", 1, "pageSize", 50, "total", 0)
                : obj());
      if (path.endsWith("/categories"))
        return json(
            List.of(
                obj(
                    "id",
                    1,
                    "name",
                    "模拟知识点",
                    "count",
                    1,
                    "answerCount",
                    0,
                    "children",
                    List.of())));
      if (path.endsWith("/getCourseSetFavoriteQuiz"))
        return obj(
            "data",
            obj(
                "currentQuizVO",
                obj("quizId", 1231),
                "favoriteQuizVO",
                List.of(obj("id", 1231, "name", "离线测试考区")),
                "courseVOList",
                List.of(obj("prefix", "xingce"))));
      if (path.endsWith("/category-exercises")) return obj("datas", List.of());
      if (path.endsWith("/getUserQuestionInfo"))
        return obj("data", obj("questionCount", 10, "yearScope", 5));
      if (path.endsWith("/exercises")) return obj("key", "fixture", "sheet", obj("difficulty", 4));
      if (path.endsWith("/getExercise")
          || path.endsWith("/getSolution")
          || path.endsWith("/getPaperSolution"))
        return obj(
            "data",
            obj(
                "ancientExerciseId",
                obj("id", 9),
                "switchVO",
                obj("requestKey", "rk", "flags", List.of("collect")),
                "staticUrl",
                obj(
                    "urls",
                    List.of(
                        "https://fixture.fbstatic.cn/"
                            + (path.endsWith("getExercise") ? "questions" : "solutions"))),
                "userAnswers",
                obj("100", obj("answer", answer, "time", 7))));
      if (path.equals("/questions")
          || path.equals("/solutions")
          || path.endsWith("/auth/solutions")) {
        var question =
            obj(
                "id",
                10,
                "globalId",
                100,
                "type",
                1,
                "content",
                "模拟题：一加一等于几？",
                "accessories",
                List.of(obj("type", 101, "options", List.of("一", "二"))),
                "materialIndexes",
                List.of(0),
                "correctAnswer",
                obj("type", 201, "choice", "1"));
        if (!path.equals("/questions")) question.addProperty("solution", "一加一等于二。");
        return obj(
            path.equals("/questions") ? "questions" : "solutions",
            List.of(question),
            "materials",
            List.of(obj("globalId", 99, "content", "模拟材料")),
            "card",
            obj("children", List.of(obj("children", List.of(obj("materialKeys", List.of(99)))))));
      }
      if (path.endsWith("/getReport"))
        return obj(
            "data",
            obj(
                "subReports",
                List.of(
                    obj("type", 0, "difficulty", 3),
                    obj(
                        "type",
                        1,
                        "courseReports",
                        List.of(obj("courseStat", obj("elapseTime", 13)))))));
      if (path.endsWith("/getCollect")) return obj("code", 0, "data", obj("ids", List.of(100)));
      if (path.endsWith("/incrUpdate")) {
        if (failSave) throw new Exception("模拟保存失败");
        answer = at(json(body).getAsJsonArray().get(0), "answer");
      }
      if (path.endsWith("/users/info")) return obj("id", 99, "nickname", "测试用户");
      if (path.endsWith("/getCurrent")) return obj("data", obj("examCategoryId", 12));
      if (path.contains("/papers/"))
        return obj(
            "list",
            List.of(
                obj(
                    "paperId",
                    13,
                    "id",
                    13,
                    "name",
                    "测试卷",
                    "combineKey",
                    "paper",
                    "encodeCheckInfo",
                    "check")),
            "pageInfo",
            obj("totalItem", 1));
      if (path.contains("/subLabels")) return json(List.of(obj("id", 4, "name", "真题")));
      if (path.endsWith("/questionIds")) return obj("data", obj("ids", List.of(10), "total", 12));
      if (path.endsWith("/giants")) return json(List.of(10, 11));
      if (path.endsWith("tiku_episodes_with_multi_type"))
        return obj("data", obj("11", List.of(obj("episode_id", 13, "title", "模拟视频"))));
      if (path.endsWith("/mediafile/meta"))
        return obj("datas", List.of(obj("url", "https://vod.fbstatic.cn/test.m3u8", "format", 3)));
      if (path.endsWith("/keypoint-tree"))
        return json(List.of(obj("id", 1, "name", "离线知识点", "questionIds", List.of(10), "count", 1)));
      return obj("code", 0);
    }
  }

  static int checks;

  static void verify(boolean truth, String label) {
    if (!truth) throw new AssertionError(label);
    checks++;
  }

  static JsonElement response(
      Controller controller, String command, JsonObject data, String expected) {
    var events = controller.dispatch(obj("command", command, "postData", data, "inc", true));
    for (var event : events) if (text(event, "command").equals(expected)) return at(event, "data");
    throw new AssertionError(command + ": " + events);
  }

  public static void main(String[] args) throws Exception {
    var fixture = new Fixture();
    var service = new Catalog(fixture, raw -> "local-playlist");
    var controller = new Controller(service, fixture, "https://board.example.invalid");
    var params =
        obj(
            "category",
            "xingce",
            "combineKey",
            "fixture",
            "id",
            10,
            "globalId",
            100,
            "answer",
            "1",
            "time",
            2,
            "exerciseId",
            9);
    if (args.length > 0 && args[0].equals("preview")) {
      var remote = new Remote(() -> "");
      var view = new LocalView(fixture, remote, fixture);
      System.out.println(view.base);
      System.out.flush();
      Runtime.getRuntime().addShutdownHook(new Thread(view::close));
      new CountDownLatch(1).await();
      return;
    }
    fixture.signed = false;
    var home = response(controller, "pageInit", obj(), "init");
    verify(
        array(home, "menu").isEmpty() && fixture.calls.isEmpty(),
        "anonymous home must stay offline");
    fixture.signed = true;
    for (String category : Quiz.CATEGORIES) {
      home = response(controller, "pageInit", obj("categoryId", category), "init");
      verify(text(home, "favoriteQuizLocationName").equals("离线测试考区"), category);
    }
    var question = response(controller, "getQuickQuestion", obj(), "getQuestion");
    var first = array(question, "questions").get(0);
    verify(
        text(first, "materialContent").equals("模拟材料")
            && text(first, "collectionState").equals("collected")
            && text(first, "userAnswer", "choice").equals("0"),
        "resume, materials and collections");
    for (String command : List.of("getQuestion", "getRealQuestion", "getSmartQuestion"))
      verify(
          text(
                  response(
                      controller,
                      command,
                      obj("id", 10, "paperId", 13, "yearScope", 10),
                      "getQuestion"),
                  "combineKey")
              .equals("fixture"),
          command);
    verify(
        fixture.calls.stream()
            .anyMatch(
                call ->
                    "FORM".equals(call.method)
                        && call.body.toString().contains("type=2")
                        && call.body.toString().contains("yearScope=10")),
        "smart form");
    fixture.failSave = true;
    response(controller, "answer", params, "message");
    verify(
        text(response(controller, "submit", params, "message"), "message").contains("未保存"),
        "do not submit unsaved answers");
    fixture.failSave = false;
    controller.dispatch(obj("command", "answer", "postData", params, "inc", true));
    var result = response(controller, "submit", params, "solution");
    verify(
        number(result, 0, "correctCount") == 1
            && number(result, 0, "totalTime") == 13
            && number(result, 0, "difficulty") == 3,
        "solution report");
    verify(
        !object(response(controller, "getSolution", params, "solution"))
            .has("leaderboardSubmissionId"),
        "history must never report");
    var score =
        obj(
            "submissionId",
            at(result, "leaderboardSubmissionId"),
            "completedAt",
            at(result, "leaderboardCompletedAt"),
            "questionCount",
            1,
            "correctCount",
            1);
    response(controller, "reportLeaderboardResult", score, "leaderboardReport");
    response(controller, "reportLeaderboardResult", score, "leaderboardReport");
    var uploads = fixture.calls.stream().filter(call -> call.url.endsWith("/results")).toList();
    verify(
        uploads.size() == 1
            && !uploads.get(0).account
            && object(json(uploads.get(0).body))
                .keySet()
                .equals(
                    Set.of(
                        "userId",
                        "nickname",
                        "submissionId",
                        "completedAt",
                        "questionCount",
                        "correctCount",
                        "winRate")),
        "private idempotent board upload");
    fixture.share = false;
    verify(
        !object(response(controller, "submit", params, "solution")).has("leaderboardSubmissionId"),
        "participation off");
    response(controller, "getLeaderboard", obj(), "leaderboard");
    verify(!fixture.calls.get(fixture.calls.size() - 1).url.contains("userId="), "anonymous public board");
    var destination = fixture.calls.get(fixture.calls.size() - 1).url;
    response(
        controller,
        "getLeaderboard",
        obj("boardBase", "https://override.invalid", "url", "https://override.invalid"),
        "leaderboard");
    verify(
        destination.equals(fixture.calls.get(fixture.calls.size() - 1).url),
        "board destination cannot be overridden by UI");
    fixture.failBoard = true;
    var unavailable = response(controller, "getLeaderboard", obj(), "leaderboardError");
    verify(
        !text(unavailable, "message").contains(URI.create(destination).getHost()),
        "board failures do not reveal the host");
    fixture.failBoard = false;
    for (String category : List.of("xingce", "shenlun")) {
      var catalog =
          response(
              controller,
              "getPaperCatalog",
              obj("category", category, "requestId", "r"),
              "paperCatalog");
      verify(
          number(catalog, 0, "total") == 1
              && !flag(catalog, "hasMore")
              && text(catalog, "requestId").equals("r"),
          "catalog " + category);
    }
    verify(
        at(
                response(
                    controller,
                    "getShenlunPaper",
                    obj("paperId", "13", "key", "key", "checkId", "check"),
                    "shenlunPaper"),
                "paper",
                "solutions")
            .isJsonArray(),
        "essay paper");
    var practice =
        response(
            controller,
            "getErrorPracticeQuestion",
            obj("categoryId", 1, "limit", 10),
            "errorPracticeQuestion");
    verify(
        number(practice, 0, "errorPagination", "total") == 12
            && !object(array(practice, "questions").get(0)).has("solution"),
        "error page and hidden solution");
    var collect =
        response(
            controller,
            "getCollectionPracticeQuestion",
            obj("fallbackQuestionIds", List.of(10)),
            "collectionPracticeQuestion");
    verify(
        text(array(collect, "solutions").get(0), "collectionState").equals("collected"),
        "collection redo");
    var grade =
        obj(
            "practiceSession",
            at(practice, "practiceSession"),
            "attempts",
            obj("100", obj("choice", "1", "time", 3)));
    var graded = response(controller, "gradePractice", grade, "practiceGraded");
    verify(
        number(graded, 0, "correctCount") == 1
            && fixture.calls.get(fixture.calls.size() - 1).url.contains("/errors/100?")
            && fixture.calls.get(fixture.calls.size() - 1).method.equals("DELETE"),
        "review grade and remove only a correct error");
    int before = fixture.calls.size();
    grade.add("practiceSession", at(collect, "practiceSession"));
    response(controller, "gradePractice", grade, "practiceGraded");
    verify(before == fixture.calls.size(), "collections do not remove errors");
    var interview =
        response(
            controller,
            "getSydwmsInterviewDetail",
            obj("category", "gwyms", "keypointId", 1, "questionIndex", 9),
            "sydwmsInterviewDetail");
    verify(
        number(interview, 0, "questionIndex") == 1
            && text(array(array(interview, "episodes").get(0), "media").get(0), "playbackUrl")
                .equals("local-playlist"),
        "interview media");
    verify(
        choice(json("10"), true).equals(List.of(0, 1)) && choice(json(0), false).equals(List.of(0)),
        "multi and zero score");
    var rewritten =
        Media.playlist(
            "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\nseg.ts",
            URI.create("https://vod.fbstatic.cn/s/list.m3u8"),
            raw -> "/registered/" + URI.create(raw).getPath());
    verify(
        rewritten.contains("URI=\"/registered//s/key\"")
            && rewritten.contains("/registered//s/seg.ts"),
        "relative HLS references");
    for (String bad :
        List.of(
            "https://tiku.fenbi.com.evil.invalid/q",
            "file:///tmp/private",
            "https://user@tiku.fenbi.com/q")) {
      boolean rejected = false;
      try {
        Remote.contentUri(bad);
      } catch (IllegalArgumentException expected) {
        rejected = true;
      }
      verify(rejected, "content origin restriction");
    }
    var http = HttpClient.newHttpClient();
    try (var remote = new Remote(() -> "");
        var view = new LocalView(fixture, remote, fixture)) {
      var homeResponse =
          http.send(
              HttpRequest.newBuilder(URI.create(view.base)).GET().build(),
              HttpResponse.BodyHandlers.ofString());
      verify(
          homeResponse.statusCode() == 200 && homeResponse.body().contains("bridge.js"),
          "packaged UI");
      var post =
          HttpRequest.newBuilder(URI.create(view.base + "command"))
              .header("X-Fenbi-UI", "1")
              .POST(HttpRequest.BodyPublishers.ofString("{\"command\":\"pageInit\"}"));
      verify(
          http.send(
                      post.copy().header("Origin", "https://outside.invalid").build(),
                      HttpResponse.BodyHandlers.discarding())
                  .statusCode()
              == 403,
          "foreign origin rejected");
      verify(
          http.send(
                  post.copy().header("Origin", view.origin).build(),
                  HttpResponse.BodyHandlers.ofString())
              .body()
              .contains("favoriteQuizLocationName"),
          "bridge round trip");
    }
    System.out.println("PASS: " + checks + " offline checks");
  }
}
