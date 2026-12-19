package com.yota.epdshell;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Local weather data used by the EPD widget and the full-screen weather app.
 * The stock Yota weather client depended on an old AccuWeather endpoint; this
 * catalog keeps the UI functional until a live provider is connected.
 */
public final class WeatherCatalog {
    public enum Icon {
        SUN, PARTLY_CLOUDY, CLOUDY, SNOW, RAIN, WIND
    }

    public static final class Hour {
        public final String time;
        public final Icon icon;
        public final int temp;

        Hour(String time, Icon icon, int temp) {
            this.time = time;
            this.icon = icon;
            this.temp = temp;
        }
    }

    public static final class Day {
        public final String label;
        public final Icon icon;
        public final String condition;
        public final int high;
        public final int low;

        Day(String label, Icon icon, String condition, int high, int low) {
            this.label = label;
            this.icon = icon;
            this.condition = condition;
            this.high = high;
            this.low = low;
        }
    }

    public static final class CityWeather {
        public final String city;
        public final int temp;
        public final String condition;
        public final String wind;
        public final int humidity;
        public final int pressure;
        public final int high;
        public final int low;
        public final Icon icon;
        public final String summary;
        public final List<Hour> hourly;
        public final List<Day> daily;

        CityWeather(String city, int temp, String condition, String wind,
                    int humidity, int pressure, int high, int low, Icon icon,
                    String summary, List<Hour> hourly, List<Day> daily) {
            this.city = city;
            this.temp = temp;
            this.condition = condition;
            this.wind = wind;
            this.humidity = humidity;
            this.pressure = pressure;
            this.high = high;
            this.low = low;
            this.icon = icon;
            this.summary = summary;
            this.hourly = Collections.unmodifiableList(hourly);
            this.daily = Collections.unmodifiableList(daily);
        }

        public String widgetCondition() {
            return condition + ", ветер " + wind;
        }

        public String tempText() {
            return temp + "°";
        }

        public String rangeText() {
            return "Днём " + high + "°, ночью " + low + "°";
        }
    }

    private static final List<CityWeather> CITIES;

    static {
        List<CityWeather> list = new ArrayList<>();
        list.add(city("Москва", -3, "Снег", "3 м/с", 84, 742, -2, -5,
                Icon.SNOW, "Небольшой снег, к вечеру похолодает.",
                new int[]{0, 1, 2, 1, -1, -3},
                new Day[]{
                        day("Сегодня", Icon.SNOW, "Снег", -2, -5),
                        day("Завтра", Icon.CLOUDY, "Облачно", -4, -7),
                        day("Пн", Icon.PARTLY_CLOUDY, "Переменная облачность", -3, -8),
                        day("Вт", Icon.SNOW, "Небольшой снег", -1, -6),
                        day("Ср", Icon.SUN, "Ясно", -5, -10)
                }));
        list.add(city("Санкт-Петербург", 0, "Снег с дождём", "4 м/с", 88, 755, 1, -2,
                Icon.RAIN, "Мокрый снег, сильный ветер с залива.",
                new int[]{0, 1, 1, 0, -1, -2},
                new Day[]{
                        day("Сегодня", Icon.RAIN, "Мокрый снег", 1, -2),
                        day("Завтра", Icon.CLOUDY, "Облачно", 0, -3),
                        day("Пн", Icon.PARTLY_CLOUDY, "Прояснения", 2, -2),
                        day("Вт", Icon.SNOW, "Снег", 0, -4),
                        day("Ср", Icon.CLOUDY, "Пасмурно", -1, -5)
                }));
        list.add(city("Казань", -6, "Облачно", "2 м/с", 80, 748, -4, -9,
                Icon.CLOUDY, "Облачно с прояснениями, без осадков.",
                new int[]{-6, -5, -4, -5, -7, -9},
                new Day[]{
                        day("Сегодня", Icon.CLOUDY, "Облачно", -4, -9),
                        day("Завтра", Icon.SNOW, "Снег", -6, -11),
                        day("Пн", Icon.SNOW, "Небольшой снег", -5, -10),
                        day("Вт", Icon.CLOUDY, "Облачно", -7, -12),
                        day("Ср", Icon.SUN, "Ясно", -8, -14)
                }));
        list.add(city("Екатеринбург", -10, "Ясно", "2 м/с", 70, 750, -8, -14,
                Icon.SUN, "Морозно и ясно, ветер слабый.",
                new int[]{-10, -9, -8, -9, -12, -14},
                new Day[]{
                        day("Сегодня", Icon.SUN, "Ясно", -8, -14),
                        day("Завтра", Icon.PARTLY_CLOUDY, "Переменная облачность", -9, -15),
                        day("Пн", Icon.CLOUDY, "Облачно", -11, -17),
                        day("Вт", Icon.SNOW, "Снег", -10, -16),
                        day("Ср", Icon.SUN, "Ясно", -8, -13)
                }));
        list.add(city("Новосибирск", -14, "Небольшой снег", "5 м/с", 78, 760, -11, -18,
                Icon.SNOW, "Снег, временами усиление ветра.",
                new int[]{-14, -13, -12, -13, -15, -18},
                new Day[]{
                        day("Сегодня", Icon.SNOW, "Небольшой снег", -11, -18),
                        day("Завтра", Icon.SNOW, "Снег", -12, -19),
                        day("Пн", Icon.CLOUDY, "Облачно", -13, -20),
                        day("Вт", Icon.PARTLY_CLOUDY, "Прояснения", -14, -19),
                        day("Ср", Icon.SUN, "Ясно", -12, -17)
                }));
        list.add(city("Владивосток", -2, "Ветрено", "7 м/с", 60, 765, 1, -5,
                Icon.WIND, "Сильный ветер, на море волнение.",
                new int[]{-2, -1, 0, -1, -2, -4},
                new Day[]{
                        day("Сегодня", Icon.WIND, "Ветрено", 1, -5),
                        day("Завтра", Icon.PARTLY_CLOUDY, "Облачно с прояснениями", 0, -6),
                        day("Пн", Icon.SUN, "Ясно", 2, -4),
                        day("Вт", Icon.CLOUDY, "Облачно", 0, -5),
                        day("Ср", Icon.SNOW, "Небольшой снег", -1, -7)
                }));
        list.add(city("Сочи", 8, "Дождь", "2 м/с", 91, 767, 10, 5,
                Icon.RAIN, "Сильный дождь, к вечеру ослабление.",
                new int[]{8, 9, 9, 8, 7, 6},
                new Day[]{
                        day("Сегодня", Icon.RAIN, "Дождь", 10, 5),
                        day("Завтра", Icon.CLOUDY, "Облачно", 9, 6),
                        day("Пн", Icon.PARTLY_CLOUDY, "Прояснения", 11, 7),
                        day("Вт", Icon.SUN, "Солнечно", 13, 8),
                        day("Ср", Icon.CLOUDY, "Облачно", 11, 7)
                }));
        CITIES = Collections.unmodifiableList(list);
    }

    private WeatherCatalog() {
    }

    private static int[] hourlyTemps(int temp) {
        return new int[]{temp, temp + 1, temp + 2, temp + 1, temp, temp - 1};
    }

    private static CityWeather city(String name, int temp, String condition,
                                    String wind, int humidity, int pressure,
                                    int high, int low, Icon icon, String summary,
                                    int[] hourlyTemps, Day[] days) {
        List<Hour> hours = new ArrayList<>();
        String[] labels = {"Сейчас", "+3 ч", "+6 ч", "+9 ч", "+12 ч", "+15 ч"};
        for (int i = 0; i < labels.length; i++) {
            hours.add(new Hour(labels[i], icon, hourlyTemps[i]));
        }
        List<Day> daily = new ArrayList<>();
        Collections.addAll(daily, days);
        return new CityWeather(name, temp, condition, wind, humidity, pressure,
                high, low, icon, summary, hours, daily);
    }

    private static Day day(String label, Icon icon, String condition, int high, int low) {
        return new Day(label, icon, condition, high, low);
    }

    public static List<CityWeather> all() {
        return CITIES;
    }

    public static String[] cityNames() {
        String[] names = new String[CITIES.size()];
        for (int i = 0; i < CITIES.size(); i++) {
            names[i] = CITIES.get(i).city;
        }
        return names;
    }

    public static CityWeather forCity(String name) {
        CityWeather found = findCity(name);
        return found != null ? found : CITIES.get(0);
    }

    /** Returns null when the city is not in the local catalog. */
    public static CityWeather findCity(String name) {
        if (name == null) {
            return null;
        }
        String trimmed = name.trim();
        for (CityWeather weather : CITIES) {
            if (weather.city.equalsIgnoreCase(trimmed)) {
                return weather;
            }
        }
        return null;
    }
}
