package dev.fenbi.idea;

import static dev.fenbi.idea.Jsons.*;

import com.google.gson.*;
import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.*;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.*;
import com.intellij.ui.content.*;
import com.intellij.ui.jcef.*;
import java.awt.*;
import java.net.URI;
import javax.swing.*;

public final class FenbiWindow implements ToolWindowFactory, DumbAware {
  public void createToolWindowContent(Project project, ToolWindow window) {
    var panel = new JPanel(new BorderLayout());
    var view = new Workspace(project, panel);
    var content = ContentFactory.getInstance().createContent(panel, "学习", false);
    content.setDisposer(view);
    window.getContentManager().addContent(content);
    view.start();
  }

  private static final class Workspace implements Host, Disposable {
    private final Project project;
    private final JPanel panel;
    private final EditorPractice practice;
    private JBCefBrowser browser;
    private LocalView view;
    private volatile boolean disposed;

    Workspace(Project project, JPanel panel) {
      this.project = project;
      this.panel = panel;
      practice = new EditorPractice(project, this::push);
    }

    void start() {
      var tools = new JPanel(new FlowLayout(FlowLayout.LEADING, 3, 2));
      for (String title : new String[] {"账号设置", "刷新", "伪装"}) {
        var button = new JButton(title);
        button.addActionListener(
            event -> {
              switch (title) {
                case "账号设置" ->
                    ShowSettingsUtil.getInstance()
                        .showSettingsDialog(project, AccountSettings.class);
                case "刷新" -> {
                  practice.clear(false);
                  if (browser != null) browser.loadURL(view.base);
                }
                case "伪装" -> push(obj("action", "toggleDisguise"));
              }
            });
        tools.add(button);
      }
      panel.add(tools, BorderLayout.NORTH);
      if (!JBCefApp.isSupported()) {
        panel.add(new JLabel("当前运行时不支持内嵌浏览器。请使用 IDEA 自带的 JetBrains Runtime。"));
        return;
      }
      try {
        var remote = new Remote(AccountSettings::cookie);
        view = new LocalView(this, remote, remote);
        browser = new JBCefBrowser(view.base);
        panel.add(browser.getComponent(), BorderLayout.CENTER);
      } catch (Exception error) {
        panel.add(new JLabel("学习窗口未能启动，请重新打开项目。"));
      }
    }

    public boolean signedIn() {
      return !AccountSettings.cookie().isBlank();
    }

    public boolean shareResults() {
      return AccountSettings.sharing();
    }

    public JsonObject settings() {
      return AccountSettings.appearance();
    }

    public void saveSettings(JsonObject update) {
      AccountSettings.update(update);
      if (update.has("editorPracticeEnabled") && !flag(update, "editorPracticeEnabled"))
        later(() -> practice.clear(true));
    }

    public void open(URI uri) {
      later(() -> BrowserUtil.browse(uri));
    }

    public boolean localPlayer(URI uri) {
      return view != null
          && uri.toASCIIString()
              .matches(
                  java.util.regex.Pattern.quote(view.base + "player.html#")
                      + "[0-9a-f]{64}\\.m3u8");
    }

    public void editor(String command, JsonElement data) {
      later(() -> practice.handle(command, data));
    }

    private void later(Runnable work) {
      SwingUtilities.invokeLater(
          () -> {
            if (!disposed && !project.isDisposed()) work.run();
          });
    }

    private void push(JsonObject event) {
      if (disposed || browser == null) return;
      String base = GSON.toJson(view.base);
      browser
          .getCefBrowser()
          .executeJavaScript(
              "if(location.origin+location.pathname==="
                  + base
                  + "){window.postMessage("
                  + GSON.toJson(event)
                  + ",location.origin)}",
              view.base,
              0);
    }

    public void dispose() {
      disposed = true;
      practice.clear(false);
      if (browser != null) Disposer.dispose(browser);
      if (view != null) view.close();
    }
  }
}
