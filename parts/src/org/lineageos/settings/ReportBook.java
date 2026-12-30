// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.TreeMap;

/** Bounded local totals. No package names, coordinates or individual battery samples. */
final class ReportBook {
    private static final int UNKNOWN = Integer.MIN_VALUE;
    private final TreeMap<LocalDate, Day> days = new TreeMap<>();
    private final ArrayDeque<String> charges = new ArrayDeque<>();
    private int lastLevel = -1;
    private SessionStats charging;
    private double peakWatts;
    boolean dirty;

    private static class Day {
        int loss = -1, gameSeconds, gameTemp = UNKNOWN, stress = -1, idleSeconds, idleLoss;
        int nightSeconds, nightLoss, pluggedSeconds, chargeTemp = UNKNOWN;

        String encode() {
            return loss + "," + gameSeconds + "," + gameTemp + "," + stress + ","
                    + idleSeconds + "," + idleLoss + "," + nightSeconds + "," + nightLoss
                    + "," + pluggedSeconds + "," + chargeTemp;
        }

        static Day parse(String[] v) {
            Day d = new Day();
            d.loss = Integer.parseInt(v[1]);
            d.gameSeconds = Integer.parseInt(v[2]);
            d.gameTemp = Integer.parseInt(v[3]);
            d.stress = Integer.parseInt(v[4]);
            d.idleSeconds = Integer.parseInt(v[5]);
            d.idleLoss = Integer.parseInt(v[6]);
            d.nightSeconds = Integer.parseInt(v[7]);
            d.nightLoss = Integer.parseInt(v[8]);
            d.pluggedSeconds = Integer.parseInt(v[9]);
            d.chargeTemp = Integer.parseInt(v[10]);
            return d;
        }

        String summary() {
            StringBuilder s = new StringBuilder("Observed battery loss   ");
            if (loss < 0) s.append("Waiting for unplugged readings");
            else s.append(loss).append(" percentage points");
            if (idleSeconds > 0) s.append("\nScreen off   ").append(drain(idleSeconds, idleLoss));
            if (nightSeconds > 0) s.append("\nOvernight   ").append(drain(nightSeconds, nightLoss));
            if (gameSeconds > 0) {
                s.append("\nGaming   ").append(time(gameSeconds)).append(temp(gameTemp));
                if (stress >= 0) s.append("\nPeak throttling   ").append(SessionStats.status(stress));
            }
            if (pluggedSeconds > 0) s.append("\nPlugged in   ").append(time(pluggedSeconds))
                    .append(temp(chargeTemp));
            if (stress >= 2) s.append("\n\nTry a lower game frame cap to reduce heat.");
            if (chargeTemp >= 400) s.append("\n\nThe battery warmed up on power. Try charging with the screen off.");
            if (nightSeconds >= 10800 && nightLoss * 3600L >= nightSeconds * 2L) {
                s.append("\n\nOvernight drain reached 2 points per hour. Check background battery use and signal strength.");
            }
            return s.toString();
        }
    }

    private static String time(int seconds) {
        return seconds < 60 ? seconds + " s" : seconds / 3600 + " h " + seconds / 60 % 60 + " min";
    }

    private static String drain(int seconds, int lost) {
        return time(seconds) + "  ·  " + lost + " points lost";
    }

    private static String temp(int tenths) {
        return tenths == UNKNOWN ? "" : "  ·  " + tenths / 10f + " °C peak";
    }

    private Day day(LocalDate date) {
        Day d = days.get(date);
        if (d == null) {
            d = new Day();
            days.put(date, d);
            dirty = true;
        }
        trim(date);
        return d;
    }

    private void trim(LocalDate date) {
        LocalDate first = date.minusDays(6);
        dirty |= days.keySet().removeIf(d -> d.isBefore(first) || d.isAfter(date));
        dirty |= charges.removeIf(c -> c.substring(0, 10).compareTo(first.toString()) < 0
                || c.substring(0, 10).compareTo(date.toString()) > 0);
    }

    void finish(boolean game, SessionStats session, long now, LocalDateTime end) {
        int seconds = (int) session.seconds(now);
        if (seconds < (game ? 1 : 60)) return;
        int loss = session.loss();
        if (!game && loss < 0) return;
        Day d = day(end.toLocalDate());
        if (game) {
            d.gameSeconds += seconds;
            d.gameTemp = Math.max(d.gameTemp, session.hottest());
            d.stress = Math.max(d.stress, session.worst());
        } else {
            d.idleSeconds += seconds;
            d.idleLoss += loss;
            // Count only uninterrupted intervals with at least two hours in midnight–07:00.
            LocalDateTime midnight = end.toLocalDate().atStartOfDay();
            LocalDateTime start = end.minusSeconds(seconds);
            LocalDateTime from = start.isAfter(midnight) ? start : midnight;
            LocalDateTime to = end.isBefore(midnight.plusHours(7)) ? end : midnight.plusHours(7);
            if (seconds >= 10800 && !to.isBefore(from.plusHours(2))) {
                d.nightSeconds += seconds;
                d.nightLoss += loss;
            }
        }
        dirty = true;
    }

    void battery(int level, int tenths, boolean plugged, double watts,
            long now, LocalDateTime end) {
        Day d = day(end.toLocalDate());
        if (plugged) {
            if (charging == null) {
                charging = new SessionStats(now, level);
                peakWatts = 0;
            }
            if (Double.isFinite(watts) && watts > peakWatts) peakWatts = watts;
            charging.sample(level, tenths, -1, true);
            lastLevel = -1;
            return;
        }
        if (charging != null) {
            charging.sample(level, tenths, -1, true);
            int seconds = (int) charging.seconds(now);
            if (seconds > 0) {
                d.pluggedSeconds += seconds;
                d.chargeTemp = Math.max(d.chargeTemp, charging.hottest());
                String power = peakWatts > 0
                        ? String.format(Locale.getDefault(), "%.1f W peak net", peakWatts)
                        : "Net power unavailable";
                charges.addFirst(end.withNano(0).withSecond(0).toString().replace('T', ' ')
                        + "  ·  " + time(seconds) + "  ·  " + charging.charge()
                        + temp(charging.hottest()) + "  ·  " + power);
                while (charges.size() > 7) charges.removeLast();
                dirty = true;
            }
            charging = null;
        }
        if (level >= 0 && lastLevel >= 0 && (d.loss < 0 || lastLevel > level)) {
            d.loss = Math.max(0, d.loss) + Math.max(0, lastLevel - level);
            dirty = true;
        }
        lastLevel = level;
    }

    String summary(LocalDate today) {
        trim(today);
        StringBuilder s = new StringBuilder();
        days.descendingMap().forEach((date, d) -> s.append(date.equals(today) ? "Today" : date)
                .append("\n").append(d.summary()).append("\n\n"));
        return s.length() == 0 ? "Waiting for battery and session data." : s.toString().trim();
    }

    String history() {
        return charges.isEmpty() ? "No completed charging sessions." : String.join("\n\n", charges);
    }

    String encode() {
        StringBuilder data = new StringBuilder();
        days.forEach((date, d) -> data.append(date).append(',').append(d.encode()).append('\n'));
        charges.forEach(c -> data.append('+').append(c).append('\n'));
        return data.toString();
    }

    static ReportBook load(String data, LocalDate today) {
        ReportBook book = new ReportBook();
        if (data != null && data.length() <= 8192) {
            for (String line : data.split("\n")) {
                try {
                    if (line.startsWith("+") && line.length() > 11 && book.charges.size() < 7) {
                        LocalDate.parse(line.substring(1, 11));
                        book.charges.addLast(line.substring(1));
                    } else {
                        String[] fields = line.split(",");
                        if (fields.length == 11) book.days.put(LocalDate.parse(fields[0]), Day.parse(fields));
                    }
                } catch (NumberFormatException | java.time.DateTimeException ignored) {
                    // Drop a damaged entry without losing the other days.
                }
            }
        }
        book.trim(today);
        return book;
    }
}
