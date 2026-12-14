package com.RobinNotBad.BiliClient.model;

public class SettingSection {
    public final String type;
    public final String id;
    public final String name;
    public final String desc;
    public final String defaultValue;
    public Object extra;
    public String oppositeKey;

    /**
     * 这一行当前是否可操作（默认 true）。
     *
     * <p>目前只有 switch 行消费它：false 时整行灰掉、开关不可勾（例如非大会员时的
     * 「每日自动领取大会员经验」）。禁用是**展示层**的判断，落盘的值原样保留——
     * 用户会员到期后开关还留着，续费回来照样生效。
     */
    public boolean enabled = true;

    public SettingSection(String type, String name, String key, String desc, String defaultValue) {
        this.type = type;
        this.id = key;
        this.name = name;
        this.desc = desc;
        this.defaultValue = defaultValue;
    }

    public SettingSection(String type, String name, String key, String desc, String defaultValue, Object extra) {
        this.type = type;
        this.id = key;
        this.name = name;
        this.desc = desc;
        this.defaultValue = defaultValue;
        this.extra = extra;
    }

    public SettingSection(String type, String name, String key, String desc, String defaultValue, Object extra, String oppositeKey) {
        this.type = type;
        this.id = key;
        this.name = name;
        this.desc = desc;
        this.defaultValue = defaultValue;
        this.extra = extra;
        this.oppositeKey = oppositeKey;
    }
}
