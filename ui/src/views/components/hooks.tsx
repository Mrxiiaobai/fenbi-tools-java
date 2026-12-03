import * as React from "react";
import { FenbiSetting } from "../../shared/types";
import { useVscodeMessage } from "../hooks/useVscodeMessage";

// Setting 类型
export type TSetting = FenbiSetting;

const applySettingStyles = (setting: TSetting) => {
  const backgroundColor = setting.backgroundColor || "#21222b";
  const root = document.documentElement;
  root.style.setProperty("--primary-color", setting.color || "#ffffff");
  root.style.setProperty("--primary-backgroundColor", backgroundColor);
  root.style.setProperty("--primary-fontSize", `${setting.fontSize || 12}px`);
  root.style.setProperty(
    "--answer-correct-color",
    setting.correctColor || "#30c9a1",
  );
  root.style.setProperty(
    "--answer-wrong-color",
    setting.wrongColor || "#ff4d4f",
  );
  const borderColor =
    setting.buttonBorderColor || setting.cardBorderColor || "#ffffff";
  root.style.setProperty("--button-border-color", borderColor);
  root.style.setProperty("--card-border-color", borderColor);

  for (const element of [
    document.documentElement,
    document.body,
    document.getElementById("root"),
    document.querySelector(".app"),
  ]) {
    element?.style.setProperty("background-color", backgroundColor, "important");
  }
};

// 默认值
const defaultSetting: TSetting = {
  color: "#ffffff",
  backgroundColor: "#ffffff",
  categoryId: "xingce",
  answerMode: "all",
  editorPracticeEnabled: false,
  needLineThrough: false,
  fontSize: 12,
  correctColor: "#30c9a1",
  wrongColor: "#ff4d4f",
  buttonBorderColor: "#ffffff",
};

// Context
const SettingContext = React.createContext<{
  setting: TSetting;
  setSetting: React.Dispatch<React.SetStateAction<TSetting>>;
}>({
  setting: defaultSetting,
  setSetting: () => undefined,
});

// Provider
export const SettingProvider: React.FC<{ children: React.ReactNode }> = ({
  children,
}) => {
  const [setting, setSetting] = React.useState<TSetting>(defaultSetting);

  useVscodeMessage(
    React.useCallback((message) => {
      if (message.command !== "setting") return;

      setSetting((prev) => {
        const nextSetting = {
          ...prev,
          ...((message.data || {}) as TSetting),
        };
        return nextSetting;
      });
    }, []),
  );

  React.useEffect(() => {
    applySettingStyles(setting);
  }, [setting]);

  return (
    <SettingContext.Provider value={{ setting, setSetting }}>
      {children}
    </SettingContext.Provider>
  );
};

// Hook，方便页面使用
export const useSetting = () => React.useContext(SettingContext);
