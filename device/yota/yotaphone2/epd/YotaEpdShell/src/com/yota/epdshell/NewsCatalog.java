package com.yota.epdshell;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Local set of news sources for the EPD widget. The stock YotaRSS app used
 * Feedly subscriptions; this catalog offers a comparable source picker without
 * requiring a Feedly account.
 */
public final class NewsCatalog {
    public static final class Source {
        public final String name;
        public final String headline;
        public final String meta;

        Source(String name, String headline, String meta) {
            this.name = name;
            this.headline = headline;
            this.meta = meta;
        }
    }

    private static final List<Source> SOURCES;

    static {
        List<Source> list = new ArrayList<>();
        list.add(new Source("Lenta.ru",
                "Курс рубля стабилен, синоптики обещают снег до конца недели",
                "Lenta.ru · 12:30"));
        list.add(new Source("РИА Новости",
                "Центробанк сохранил ключевую ставку на прежнем уровне",
                "РИА Новости · 12:15"));
        list.add(new Source("ТАСС",
                "В Москве открыли новые станции метро",
                "ТАСС · 11:50"));
        list.add(new Source("РБК",
                "Российские биржи завершили неделю ростом",
                "РБК · 12:05"));
        list.add(new Source("Коммерсантъ",
                "Правительство обсудит меры поддержки производителей",
                "Коммерсантъ · 12:00"));
        list.add(new Source("Газета.Ru",
                "Ученые рассказали о влиянии зимнего света на сон",
                "Газета.Ru · 11:40"));
        SOURCES = Collections.unmodifiableList(list);
    }

    private NewsCatalog() {
    }

    public static List<Source> all() {
        return SOURCES;
    }

    public static String[] names() {
        String[] names = new String[SOURCES.size()];
        for (int i = 0; i < SOURCES.size(); i++) {
            names[i] = SOURCES.get(i).name;
        }
        return names;
    }

    public static Source forSource(String name) {
        for (Source source : SOURCES) {
            if (source.name.equals(name)) {
                return source;
            }
        }
        return SOURCES.get(0);
    }
}
