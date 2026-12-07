package org.jimm.android.ui;

import android.content.Context;

import org.jimm.android.R;
import org.jimm.legacy.protocol.QipXStatus;
import org.jimm.legacy.protocol.SsiPrivacy;

public final class UiStatusLabels {
    private UiStatusLabels() { }

    public static String presence(Context context, String label) {
        if (label == null) return "";
        int id = switch (label) {
            case "Free for chat" -> R.string.label_free_for_chat;
            case "Angry" -> R.string.label_angry;
            case "Depression" -> R.string.label_depression;
            case "At home" -> R.string.label_at_home;
            case "At work" -> R.string.label_at_work;
            case "Eating" -> R.string.label_eating;
            case "Away" -> R.string.label_away;
            case "Not available" -> R.string.label_not_available;
            case "Occupied" -> R.string.label_occupied;
            case "Do not disturb" -> R.string.label_do_not_disturb;
            case "Online" -> R.string.label_online;
            case "Invisible" -> R.string.label_invisible;
            case "Offline" -> R.string.label_offline;
            case "Unknown" -> R.string.label_unknown;
            case "Invisible for all" -> R.string.label_invisible_for_all;
            default -> 0;
        };
        return id == 0 ? label : context.getString(id);
    }

    public static String extended(Context context, String label) {
        if (label == null || label.isEmpty()) return "";
        if ("On the way".equals(label)) return context.getString(R.string.label_on_the_way);
        int id = switch (QipXStatus.fromName(label)) {
            case NONE -> R.string.label_none;
            case ANGRY -> R.string.label_angry;
            case DUCK -> R.string.label_duck;
            case TIRED -> R.string.label_tired;
            case PARTY -> R.string.label_party;
            case BEER -> R.string.label_beer;
            case THINKING -> R.string.label_thinking;
            case EATING -> R.string.label_eating;
            case TV -> R.string.label_tv;
            case FRIENDS -> R.string.label_friends;
            case COFFEE -> R.string.label_coffee;
            case MUSIC -> R.string.label_music;
            case BUSINESS -> R.string.label_business;
            case CAMERA -> R.string.label_camera;
            case FUNNY -> R.string.label_funny;
            case PHONE -> R.string.label_phone;
            case GAMES -> R.string.label_games;
            case COLLEGE -> R.string.label_college;
            case SHOPPING -> R.string.label_shopping;
            case SICK -> R.string.label_sick;
            case SLEEPING -> R.string.label_sleeping;
            case SURFING -> R.string.label_surfing;
            case INTERNET -> R.string.label_internet;
            case ENGINEERING -> R.string.label_engineering;
            case TYPING -> R.string.label_typing;
            case CHINA1 -> R.string.label_picnic;
            case CHINA2 -> R.string.label_ppc;
            case CHINA3 -> R.string.label_mobile;
            case CHINA4 -> R.string.label_relaxing;
            case CHINA5 -> R.string.label_wc;
            case DE1 -> R.string.label_question;
            case DE2 -> R.string.label_ironing_clothes;
            case DE3 -> R.string.label_heart;
            case RU_LOVE -> R.string.label_in_love;
            case RU_SEARCH -> R.string.ui_search;
            case RU_JOURNAL -> R.string.label_diary;
            case SEX -> R.string.label_sex;
            case SMOKING -> R.string.label_smoking;
        };
        return context.getString(id);
    }

    public static String privacy(Context context, SsiPrivacy.Mode mode) {
        return context.getString(switch (mode) {
            case EVERYONE -> R.string.label_visible_for_all;
            case PERMIT_LIST -> R.string.label_visible_only_for_visible_list;
            case DENY_LIST -> R.string.label_visible_for_all_except_invisible_list;
            case CONTACTS -> R.string.label_visible_only_for_contact_list;
            case NOBODY -> R.string.label_invisible_for_all;
        });
    }

    public static String rule(Context context, SsiPrivacy.Rule rule) {
        return context.getString(rule == SsiPrivacy.Rule.VISIBLE
                ? R.string.label_visible_list : R.string.label_invisible_list);
    }
}
