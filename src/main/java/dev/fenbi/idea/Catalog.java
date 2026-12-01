package dev.fenbi.idea;

import static dev.fenbi.idea.Jsons.*;
import static dev.fenbi.idea.Remote.*;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;
import java.util.function.Function;

final class Catalog extends Quiz {
  private final Function<String, String> playback;

  private record ReviewPage(String category, boolean collection, JsonObject document) {}

  private final LinkedHashMap<String, ReviewPage> pages = new LinkedHashMap<>();

  Catalog(Transport remote, Function<String, String> playback) {
    super(remote);
    this.playback = playback;
  }

  private JsonElement fallback(String first, String second) throws Exception {
    try {
      return get(first);
    } catch (Exception ignored) {
      return get(second);
    }
  }

  JsonObject papers(String category, JsonObject params) throws Exception {
    int page = Math.max(1, number(params, 1, "page")),
        size = clamp(number(params, 12, "pageSize"), 1, 50);
    String label = text(params, "labelId"), exam = text(params, "examCatId");
    String base = api(category.equals("zhyynl") ? "sydw" : category);
    var labels = new JsonArray();
    var papers = new JsonArray();
    JsonElement result;
    if (category.equals("shenlun")) {
      if (exam.isEmpty())
        exam =
            text(
                optional(TIKU + "/activity/userexamcategory/getCurrent?" + NOW),
                "data",
                "examCategoryId");
      if (label.isEmpty()) label = "0";
      String extra = NOW + "&" + query("examcatid", exam);
      labels.add(obj("id", "0", "name", "推荐"));
      for (var node : essayLabels(array(get(base + "/subLabels/v2?" + extra))))
        if (!text(node, "id").equals("0")) labels.add(node);
      result =
          get(
              base
                  + "/papers/"
                  + (label.equals("0") ? "recommend" : "v2")
                  + "?"
                  + query("toPage", page - 1, "pageSize", size, "labelId", label)
                  + "&"
                  + extra);
      if (!at(result, "list").isJsonArray()) throw new IOException("申论试卷目录加载失败");
      for (var item : array(result, "list")) {
        object(item).addProperty("name", first(item, "content", "name", "paperName", "sheetName"));
        papers.add(item);
      }
    } else {
      var rawLabels = fallback(base + "/subLabels?" + NOW, base + "/subLabels/v2?" + NOW);
      for (var item : records(rawLabels, "id", "labelId", "name", "title")) {
        if (!item.has("id")) item.add("id", at(item, "labelId"));
        item.addProperty("name", first(item, "name", "title", "labelName"));
        labels.add(item);
      }
      String query = query("toPage", page - 1, "pageSize", size, "labelId", label);
      result = fallback(base + "/papers/?" + query, base + "/papers/v2?" + query);
      for (var item : records(result, "id", "paperId", "name", "title", "paperName")) {
        if (!item.has("id")) item.add("id", at(item, "paperId"));
        item.addProperty("name", first(item, "name", "title", "paperName"));
        papers.add(item);
      }
    }
    int count = total(result, -1);
    return obj(
        "requestId",
        at(params, "requestId"),
        "examCatId",
        exam,
        "page",
        page,
        "pageSize",
        size,
        "total",
        count < 0 ? null : count,
        "hasMore",
        count < 0 ? papers.size() >= size : (long) page * size < count,
        "labels",
        labels,
        "papers",
        papers);
  }

  private JsonArray essayLabels(JsonArray nodes) {
    var result = new JsonArray();
    for (var node : nodes) {
      var meta = at(node, "labelMeta");
      var id = at(node, "id");
      if (id == NIL) id = at(meta, "id");
      var name = first(node, "name");
      if (name.isEmpty()) name = text(meta, "name");
      if (id != NIL && !name.isEmpty())
        result.add(
            obj(
                "id",
                id,
                "name",
                name,
                "children",
                essayLabels(
                    array(
                        node,
                        at(node, "childrenLabels").isJsonArray()
                            ? "childrenLabels"
                            : "children"))));
    }
    return result;
  }

  JsonObject essayPaper(JsonObject params) throws Exception {
    String extra = NOW + "&" + query("examcatid", text(params, "examCatId"));
    var envelope =
        get(
            exercise("getPaperSolution")
                + query(
                    "format",
                    "html",
                    "routecs",
                    "shenlun",
                    "key",
                    need(params, "key"),
                    "paperId",
                    need(params, "paperId"),
                    "checkId",
                    need(params, "checkId"))
                + "&"
                + extra);
    var doc = staticDoc(envelope, "shenlun", extra, true);
    collections(array(doc, "solutions"), at(envelope, "data", "switchVO"), "shenlun");
    return obj("requestId", at(params, "requestId"), "paper", doc);
  }

  JsonObject practice(String category, JsonObject params, boolean collection, boolean review)
      throws Exception {
    int page = Math.max(1, number(params, 1, "page")),
        limit = clamp(number(params, 10, "limit"), 1, 100);
    int offset = Math.multiplyExact(page - 1, limit);
    var selected = ids(at(params, "questionIds"));
    var fallback = ids(at(params, "fallbackQuestionIds"));
    int total = number(params, 0, "total");
    if (total <= 0) total = Math.max(fallback.size(), selected.size());
    if (selected.isEmpty() && offset < fallback.size())
      selected = fallback.subList(offset, Math.min(offset + limit, fallback.size()));
    if (selected.isEmpty() && !collection) {
      var result =
          get(
              api(category)
                  + "/questionIds?"
                  + query(
                      "type",
                      "errors",
                      "categoryId",
                      need(params, "categoryId"),
                      "offset",
                      offset,
                      "limit",
                      limit,
                      "order",
                      "desc",
                      "timeRange",
                      0)
                  + "&"
                  + NOW);
      selected = ids(result);
      total = Math.max(total, total(result, selected.size()));
      if (selected.size() > limit)
        selected =
            selected.subList(
                Math.min(offset, selected.size()), Math.min(offset + limit, selected.size()));
    }
    if (selected.isEmpty()) throw new IOException("本页没有可练习的题目，请返回刷新目录");
    var solutions = new ArrayList<JsonObject>();
    var materials = new JsonArray();
    var shown = new HashSet<String>();
    for (int start = 0; start < selected.size(); start += 100) {
      String batch =
          String.join(",", selected.subList(start, Math.min(start + 100, selected.size())));
      var payload =
          get(
              api(category)
                  + "/universal/auth/solutions?"
                  + query("type", collection ? 2 : 1, "questionIds", batch)
                  + "&"
                  + NOW);
      var local = array(payload, "materials");
      local.forEach(materials::add);
      var metadata = new HashMap<String, JsonElement>();
      if (collection || review)
        for (var entry :
            array(optional(api(category) + "/question/meta?" + query("ids", batch) + "&" + NOW)))
          metadata.put(text(entry, "id"), entry);
      for (var item : records(payload, "content", "solution", "globalId", "questionId")) {
        String id = first(item, "id", "globalId", "questionId", "idStr");
        if (metadata.containsKey(id)) item.add("meta", metadata.get(id));
        if (collection) item.addProperty("collectionState", "collected");
        var indexes = array(item, "materialIndexes");
        if (!indexes.isEmpty()) {
          int idx = number(indexes.get(0), -1);
          if (idx >= 0 && idx < local.size()) {
            String content = text(local.get(idx), "content");
            if (shown.add(content)) item.addProperty("materialContent", content);
          }
        }
        solutions.add(item);
      }
    }
    if (solutions.isEmpty()) throw new IOException("未能取得题目内容");
    var order = new HashMap<String, Integer>();
    for (int index = 0; index < selected.size(); index++) order.put(selected.get(index), index);
    solutions.sort(
        Comparator.comparingInt(
            item ->
                order.getOrDefault(
                    first(item, "id", "globalId", "questionId", "idStr"), Integer.MAX_VALUE)));
    var out =
        obj(
            "materials",
            materials,
            "questionCount",
            total,
            "errorPagination",
            obj(
                "categoryId",
                at(params, "categoryId"),
                "page",
                page,
                "limit",
                limit,
                "total",
                total,
                "questionIds",
                selected));
    if (collection || review) out.add("solutions", json(solutions));
    if (review) {
      out.addProperty("correctCount", 0);
      out.add("totalTime", at(params, "totalTime"));
      out.add("leaderboardSubmissionId", at(params, "leaderboardSubmissionId"));
      out.add("leaderboardCompletedAt", at(params, "completedAt"));
    } else {
      var questions = new JsonArray();
      for (var sol : solutions) {
        var question = sol.deepCopy();
        question.remove("solution");
        question.remove("userAnswer");
        questions.add(question);
      }
      out.add("questions", questions);
      String session = UUID.randomUUID().toString();
      out.addProperty("practiceSession", session);
      var snapshot = out.deepCopy();
      snapshot.add("solutions", json(solutions));
      if (pages.size() >= 4) pages.remove(pages.keySet().iterator().next());
      pages.put(session, new ReviewPage(category, collection, snapshot));
    }
    return out;
  }

  JsonObject grade(JsonObject params) throws Exception {
    var page = pages.get(need(params, "practiceSession"));
    if (page == null) throw new IOException("此练习已过期，请返回目录重试");
    var doc = page.document.deepCopy();
    var attempts = at(params, "attempts");
    int count = 0, correct = 0;
    var failed = new ArrayList<String>();
    for (var item : array(doc, "solutions")) {
      String key = first(item, "globalId", "id");
      var attempt = at(attempts, key);
      var entry = object(item);
      entry.remove("userAnswer");
      entry.remove("answerTime");
      if (at(attempt, "choice") == NIL) continue;
      entry.add("userAnswer", obj("choice", at(attempt, "choice"), "type", 201));
      entry.addProperty("answerTime", number(attempt, 0, "time"));
      boolean multiple = number(item, 1, "type") == 2;
      var actual = choice(at(attempt, "choice"), multiple);
      if (actual.isEmpty()) continue;
      count++;
      if (actual.equals(choice(at(item, "correctAnswer", "choice"), multiple))) {
        correct++;
        if (!page.collection)
          try {
            call("DELETE", api(page.category) + "/errors/" + enc(key) + "?" + NOW, null);
          } catch (Exception ignored) {
            failed.add(key);
          }
      }
    }
    doc.addProperty("correctCount", correct);
    doc.addProperty("questionCount", array(doc, "solutions").size());
    doc.addProperty("answeredCount", count);
    doc.addProperty("totalTime", Math.max(0, number(params, 0, "totalTime")));
    doc.addProperty("leaderboardCompletedAt", java.time.Instant.now().toString());
    if (!failed.isEmpty()) doc.addProperty("cleanupWarning", failed.size() + " 道题未能移出错题本");
    pages.remove(text(params, "practiceSession"));
    return doc;
  }

  JsonObject interview(String category, JsonObject params) throws Exception {
    if (!Set.of("sydwms", "gwyms").contains(category)) throw new IOException("请选择面试科目");
    var giants =
        array(
            get(
                api(category)
                    + "/giants?"
                    + query("keypointId", need(params, "keypointId"))
                    + "&"
                    + VIDEO));
    if (giants.isEmpty()) throw new IOException("未获取到面试题目");
    int index = clamp(number(params, 0, "questionIndex"), 0, giants.size() - 1);
    String id = text(giants.get(index));
    var result =
        get(
            api(category)
                + "/universal/auth/solutions?type=9&"
                + query("questionIds", id)
                + "&"
                + VIDEO);
    var questions = records(result, "content", "solution", "stem", "globalId", "questionId");
    JsonElement materials = at(result, "materials");
    for (String outer : List.of("data", "datas", "solutions"))
      if (materials == NIL) materials = at(result, outer, "materials");
    var res =
        get(
            KE
                + "/api/gwy/v3/episodes/tiku_episodes_with_multi_type?"
                + query("tiku_ids", id, "tiku_prefix", category, "tiku_type", 5)
                + "&"
                + VIDEO);
    var table = at(res, "data") == NIL ? res : at(res, "data");
    var episodes = records(at(table, id), "episodeId", "episode_id", "id", "title");
    for (var episode : episodes) {
      String episodeId = first(episode, "episodeId", "episode_id", "id");
      if (episodeId.isEmpty()) continue;
      var meta =
          optional(
              KE
                  + "/api/gwy/v3/episodes/"
                  + enc(episodeId)
                  + "/mediafile/meta?content_id=0&biz_type=100&"
                  + VIDEO);
      var media = at(meta, "datas");
      if (media == NIL) media = at(meta, "data");
      if (media == NIL) media = meta;
      for (var resource : records(media, "url")) {
        String url = text(resource, "url");
        if (number(resource, 0, "format") == 3 || url.toLowerCase(Locale.ROOT).contains("m3u8")) {
          String playable = playback.apply(url);
          if (playable != null) resource.addProperty("playbackUrl", playable);
        }
      }
      episode.add("media", media);
      episode.add("meta", meta);
    }
    var notes = optional(api(category) + "/notes?" + query("questionIds", id) + "&" + VIDEO);
    JsonElement note = NIL;
    for (String field : List.of("data", "datas", "notes")) if (note == NIL) note = at(notes, field);
    return obj(
        "category",
        category,
        "materials",
        materials == NIL ? List.of() : materials,
        "questions",
        questions,
        "solutions",
        questions,
        "episodes",
        episodes,
        "notes",
        note,
        "questionId",
        giants.get(index),
        "questionIndex",
        index,
        "questionCount",
        giants.size(),
        "questionIds",
        giants);
  }
}
