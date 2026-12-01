package dev.fenbi.idea;

import static dev.fenbi.idea.Jsons.*;

import com.google.gson.*;
import com.intellij.ide.BrowserUtil;
import com.intellij.lang.Commenter;
import com.intellij.lang.LanguageCommenters;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.colors.*;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.impl.EditorEmbeddedComponentManager;
import com.intellij.openapi.fileEditor.*;
import com.intellij.openapi.fileTypes.LanguageFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.JBColor;
import java.awt.*;
import java.awt.event.*;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import org.jsoup.nodes.Entities;

final class EditorPractice {
  private final Project project;
  private final Consumer<JsonObject> send;
  private EditorEx editor;
  private Inlay<?> inlay;
  private JPanel block;
  private JEditorPane note;
  private JScrollPane scroll;
  private ComponentAdapter resize;
  private String session = "", prefix = "//", suffix = "";
  private int indentation, currentIndex;
  private final List<Picture> pictures = new ArrayList<>();

  private record Picture(URI uri, int width, int height) {}

  EditorPractice(Project project, Consumer<JsonObject> send) {
    this.project = project;
    this.send = send;
  }

  void handle(String command, JsonElement data) {
    if (project.isDisposed()) return;
    if (command.equals("closeEditorPractice")) {
      if (session.equals(text(data))) clear(false);
      return;
    }
    String requested = text(data, "session");
    if (requested.isBlank() || command.equals("updateEditorPractice") && !requested.equals(session))
      return;
    if (!requested.equals(session)) {
      clear(false);
      var active = FileEditorManager.getInstance(project).getSelectedTextEditor();
      if (!(active instanceof EditorEx selected) || selected.isDisposed()) {
        send.accept(Controller.event("editorPracticeClosed", requested));
        send.accept(Controller.event("message", obj("message", "请先打开代码文件并放好光标，再打开注释答题")));
        return;
      }
      attach(selected, requested);
    }
    if (inlay == null || !inlay.isValid()) {
      clear(true);
      return;
    }
    render(data);
  }

  private void attach(EditorEx selected, String requested) {
    editor = selected;
    session = requested;
    var document = editor.getDocument();
    int line = document.getLineNumber(editor.getCaretModel().getOffset());
    int anchor = document.getLineStartOffset(line),
        first = anchor,
        end = document.getLineEndOffset(line);
    var chars = document.getCharsSequence();
    while (first < end && (chars.charAt(first) == ' ' || chars.charAt(first) == '\t')) first++;
    indentation = Math.max(0, editor.offsetToXY(first).x - editor.offsetToXY(anchor).x);
    var file = FileDocumentManager.getInstance().getFile(document);
    prefix = "//";
    suffix = "";
    if (file != null && file.getFileType() instanceof LanguageFileType type) {
      Commenter syntax = LanguageCommenters.INSTANCE.forLanguage(type.getLanguage());
      if (syntax != null && syntax.getLineCommentPrefix() != null)
        prefix = syntax.getLineCommentPrefix();
      else if (syntax != null
          && syntax.getBlockCommentPrefix() != null
          && syntax.getBlockCommentSuffix() != null) {
        prefix = syntax.getBlockCommentPrefix();
        suffix = " " + syntax.getBlockCommentSuffix();
      }
    }
    block = new JPanel(new BorderLayout());
    block.setOpaque(false);
    note = prose();
    scroll =
        new JScrollPane(
            note,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    scroll.setBorder(null);
    scroll.setOpaque(false);
    scroll.getViewport().setOpaque(false);
    block.add(scroll, BorderLayout.CENTER);
    var properties =
        new EditorEmbeddedComponentManager.Properties(
            EditorEmbeddedComponentManager.ResizePolicy.none(),
            null,
            false,
            true,
            false,
            0,
            anchor);
    inlay = EditorEmbeddedComponentManager.getInstance().addComponent(selected, block, properties);
    if (inlay == null) return;
    Inlay<?> attached = inlay;
    Disposer.register(
        attached,
        () -> {
          if (inlay == attached) clear(true);
        });
    resize =
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent event) {
            if (inlay == attached) fit();
          }
        };
    editor.getScrollPane().getViewport().addComponentListener(resize);
  }

  private JEditorPane prose() {
    var pane = new JEditorPane("text/html", "");
    pane.setEditable(false);
    pane.setOpaque(false);
    pane.setBorder(null);
    pane.setMargin(new Insets(0, 0, 0, 0));
    pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
    pane.setFont(editor.getColorsScheme().getFont(EditorFontType.PLAIN));
    return pane;
  }

  private void render(JsonElement data) {
    currentIndex = number(data, 0, "index");
    int total = number(data, 1, "total");
    var options = array(data, "options");
    var selected = ids(at(data, "selected"));
    pictures.clear();
    Color comment =
        editor
            .getColorsScheme()
            .getAttributes(DefaultLanguageHighlighterColors.LINE_COMMENT)
            .getForegroundColor();
    if (comment == null) comment = editor.getColorsScheme().getDefaultForeground();
    String link = hex(JBColor.namedColor("Link.activeForeground", new JBColor(0x315d9e, 0x89b6ed)));
    var html = new StringBuilder("<html><body style='margin:0;color:" + hex(comment) + "'>");
    paragraph(
        html, (currentIndex + 1) + " / " + total + " · " + (flag(data, "multiple") ? "多选" : "单选"));
    paragraph(html, parts(array(data, "material"), link));
    paragraph(html, parts(array(data, "stem"), link));
    for (int index = 0; index < options.size(); index++)
      paragraph(
          html, Character.toString('A' + index) + ". " + parts(array(options.get(index)), link));
    note.setText(html.append("</body></html>").toString());
    note.setCaretPosition(0);
    for (var listener : note.getHyperlinkListeners()) note.removeHyperlinkListener(listener);
    String token = session;
    int index = currentIndex;
    var images = List.copyOf(pictures);
    note.addHyperlinkListener(
        event -> {
          String target = event.getDescription();
          if (target == null || !target.startsWith("pic:")) return;
          int position = Integer.parseInt(target.substring(4));
          if (position < 0
              || position >= images.size()
              || !token.equals(session)
              || index != currentIndex) return;
          var image = images.get(position);
          switch (event.getEventType().toString()) {
            case "ENTERED" ->
                note.setToolTipText(
                    "<html><img src='"
                        + Entities.escape(image.uri.toASCIIString())
                        + "' width='"
                        + image.width
                        + "'"
                        + (image.height > 0 ? " height='" + image.height + "'" : "")
                        + "><br>点击查看原图</html>");
            case "EXITED" -> note.setToolTipText(null);
            case "ACTIVATED" -> BrowserUtil.browse(image.uri);
          }
        });
    var actions = prose();
    var row = new StringBuilder("<html><body style='margin:0'>");
    for (int offset = 0; offset < options.size(); offset++)
      action(
          row,
          "answer:" + offset,
          (selected.contains(String.valueOf(offset)) ? "✓ " : "")
              + Character.toString('A' + offset),
          link);
    if (index > 0) action(row, "previous", "上一题", link);
    if (index + 1 < total) action(row, "next", "下一题", link);
    action(row, "submit", "交卷", link);
    action(row, "close", "关闭答题", link);
    actions.setText(row.append("</body></html>").toString());
    actions.setCaretPosition(0);
    actions.addHyperlinkListener(
        event -> {
          if (event.getEventType() != HyperlinkEvent.EventType.ACTIVATED
              || !token.equals(session)
              || currentIndex != index) return;
          String verb = event.getDescription();
          if (verb.equals("close")) {
            AccountSettings.update(obj("editorPracticeEnabled", false));
            send.accept(Controller.event("setting", obj("editorPracticeEnabled", false)));
            clear(true);
            return;
          }
          Object value = verb.startsWith("answer:") ? Integer.valueOf(verb.substring(7)) : verb;
          send.accept(
              Controller.event(
                  "editorPracticeAction", obj("session", token, "index", index, "action", value)));
        });
    var layout = (BorderLayout) block.getLayout();
    var previous = layout.getLayoutComponent(BorderLayout.SOUTH);
    if (previous != null) block.remove(previous);
    block.add(actions, BorderLayout.SOUTH);
    fit();
  }

  private static String hex(Color color) {
    return String.format("#%06x", color.getRGB() & 0xffffff);
  }

  private static void action(StringBuilder html, String command, String label, String color) {
    html.append("<a style='color:")
        .append(color)
        .append(";text-decoration:none' href='")
        .append(command)
        .append("'>")
        .append(label)
        .append("</a>&nbsp;&nbsp; ");
  }

  private String parts(JsonArray parts, String color) {
    var out = new StringBuilder();
    for (var part : parts) {
      if (part.isJsonPrimitive()) {
        out.append(Entities.escape(text(part)));
        continue;
      }
      try {
        var uri = Remote.contentUri(need(part, "image"));
        int natural = number(part, 300, "width"), height = number(part, 0, "height");
        int width = clamp(natural, 1, 480);
        height = natural > 0 ? (int) Math.min(480, (long) height * width / natural) : 0;
        int id = pictures.size();
        pictures.add(new Picture(uri, width, height));
        action(out, "pic:" + id, "〔题图 " + (id + 1) + "〕", color);
      } catch (RuntimeException ignored) {
        out.append("〔图片〕");
      }
    }
    return out.toString();
  }

  private void paragraph(StringBuilder html, String value) {
    for (String line : value.split("\\R"))
      if (!line.isBlank())
        html.append(Entities.escape(prefix))
            .append(' ')
            .append(line.strip())
            .append(Entities.escape(suffix))
            .append("<br>");
  }

  private void fit() {
    if (inlay == null || !inlay.isValid() || editor.isDisposed()) return;
    var visible = editor.getScrollingModel().getVisibleArea();
    int width = Math.max(100, visible.width - 8),
        left = Math.min(indentation, width / 3),
        inner = Math.max(80, width - left - 18);
    block.setBorder(BorderFactory.createEmptyBorder(2, left, 4, 4));
    note.setSize(inner, Short.MAX_VALUE);
    var actions =
        (JEditorPane) ((BorderLayout) block.getLayout()).getLayoutComponent(BorderLayout.SOUTH);
    if (actions == null) return;
    actions.setSize(inner, Short.MAX_VALUE);
    int controls = actions.getPreferredSize().height;
    int body =
        clamp(
            note.getPreferredSize().height,
            editor.getLineHeight(),
            Math.max(editor.getLineHeight() * 4, visible.height * 2 / 3));
    scroll.setPreferredSize(new Dimension(inner, body));
    block.setPreferredSize(new Dimension(width, body + controls + 6));
    block.revalidate();
    inlay.update();
    block.repaint();
  }

  void clear(boolean notify) {
    String previous = session;
    session = "";
    if (editor != null && resize != null && !editor.isDisposed())
      editor.getScrollPane().getViewport().removeComponentListener(resize);
    resize = null;
    var old = inlay;
    inlay = null;
    if (old != null && old.isValid()) Disposer.dispose(old);
    editor = null;
    block = null;
    note = null;
    scroll = null;
    pictures.clear();
    if (notify && !previous.isBlank() && !project.isDisposed())
      send.accept(Controller.event("editorPracticeClosed", previous));
  }
}
