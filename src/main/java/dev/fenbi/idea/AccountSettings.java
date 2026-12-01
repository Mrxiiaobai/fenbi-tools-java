package dev.fenbi.idea;

import static dev.fenbi.idea.Jsons.*;

import com.google.gson.*;
import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.options.*;
import com.intellij.openapi.progress.ProgressManager;
import java.util.*;
import javax.swing.*;

public final class AccountSettings implements Configurable {
  private static final String PREFIX = "fenbi.idea.";
  private static final CredentialAttributes ACCOUNT =
      new CredentialAttributes("Fenbi Tools / fenbi.com");
  private JPasswordField secret;
  private JCheckBox forget, share;
  private JPanel panel;

  static String cookie() {
    return Objects.requireNonNullElse(PasswordSafe.getInstance().getPassword(ACCOUNT), "");
  }

  static boolean sharing() {
    return PropertiesComponent.getInstance().getBoolean(PREFIX + "share", false);
  }

  private static JsonObject defaults() {
    return obj(
        "color",
        "#ffffff",
        "backgroundColor",
        "#21222b",
        "answerMode",
        "all",
        "editorPracticeEnabled",
        false,
        "needLineThrough",
        false,
        "fontSize",
        12,
        "correctColor",
        "#30c9a1",
        "wrongColor",
        "#ff4d4f",
        "buttonBorderColor",
        "#ffffff",
        "canvasBrushColor",
        "#ff0000",
        "canvasBrushWidth",
        3);
  }

  static JsonObject appearance() {
    var result = defaults();
    try {
      var saved =
          JsonParser.parseString(
              PropertiesComponent.getInstance().getValue(PREFIX + "appearance", "{}"));
      for (String key : result.keySet()) if (at(saved, key) != NIL) result.add(key, at(saved, key));
    } catch (RuntimeException ignored) {
    }
    return result;
  }

  static synchronized void update(JsonObject update) {
    var result = appearance();
    for (String key : defaults().keySet()) {
      var value = at(update, key);
      if (!value.isJsonPrimitive()) continue;
      switch (key) {
        case "fontSize", "canvasBrushWidth" ->
            result.addProperty(key, clamp(number(value, 12), 1, 96));
        case "needLineThrough", "editorPracticeEnabled" -> result.addProperty(key, flag(value));
        case "answerMode" ->
            result.addProperty(key, text(value).equals("single") ? "single" : "all");
        default -> {
          if (text(value).matches("#[0-9a-fA-F]{3,8}|[a-zA-Z]{1,20}")) result.add(key, value);
        }
      }
    }
    PropertiesComponent.getInstance().setValue(PREFIX + "appearance", GSON.toJson(result));
  }

  public String getDisplayName() {
    return "Fenbi Tools";
  }

  public JComponent createComponent() {
    panel = new JPanel();
    panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
    secret = new JPasswordField(40);
    PropertiesComponent.getInstance().unsetValue(PREFIX + "board");
    forget = new JCheckBox("删除已保存的 Cookie");
    share = new JCheckBox("参加排行榜并上报新交卷的客观题成绩");
    for (JComponent component :
        List.of(
            new JLabel("粉笔 Cookie（留空保留原值，使用 IDEA 凭据库保存）"),
            secret,
            forget,
            share,
            new JLabel("启用后仅提交昵称、哈希标识、交卷时间及题量统计，不发送 Cookie 或题目。"))) {
      component.setAlignmentX(0);
      component.setMaximumSize(
          new java.awt.Dimension(Integer.MAX_VALUE, component.getPreferredSize().height + 4));
      panel.add(component);
      panel.add(Box.createVerticalStrut(6));
    }
    reset();
    return panel;
  }

  public boolean isModified() {
    return secret != null
        && (secret.getDocument().getLength() > 0
            || forget.isSelected()
            || share.isSelected() != sharing());
  }

  public void apply() throws ConfigurationException {
    char[] chars = secret.getPassword();
    try {
      String value = new String(chars).trim();
      if (value.contains("\n") || value.contains("\r"))
        throw new ConfigurationException("Cookie 不能包含换行");
      if (forget.isSelected() || !value.isBlank()) {
        String next = forget.isSelected() ? null : value;
        ProgressManager.getInstance()
            .runProcessWithProgressSynchronously(
                () -> PasswordSafe.getInstance().setPassword(ACCOUNT, next), "保存粉笔账号", false, null);
      }
    } finally {
      Arrays.fill(chars, '\0');
    }
    PropertiesComponent.getInstance().setValue(PREFIX + "share", share.isSelected(), false);
    reset();
  }

  public void reset() {
    if (secret == null) return;
    secret.setText("");
    share.setSelected(sharing());
    forget.setSelected(false);
  }

  public void disposeUIResources() {
    if (secret != null) secret.setText("");
    panel = null;
    secret = null;
    share = null;
    forget = null;
  }
}
