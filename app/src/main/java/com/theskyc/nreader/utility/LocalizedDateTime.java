package com.theskyc.nreader.utility;

import android.content.Context;
import android.icu.text.DateFormat;
import android.icu.text.RelativeDateTimeFormatter;
import android.icu.text.RelativeDateTimeFormatter.Direction;
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit;
import android.text.format.DateUtils;

import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Locale;

public final class LocalizedDateTime {
    private LocalizedDateTime() {}

    public static String formatDeadline(Context context, long timestamp) {
        String skeleton = android.text.format.DateFormat.is24HourFormat(context) ? "yMMMdHm" : "yMMMdhm";
        return DateFormat.getInstanceForSkeleton(skeleton, locale(context)).format(new Date(timestamp));
    }

    public static String formatRelative(Context context, long timestamp, long now) {
        long elapsed = Math.abs(now - timestamp);
        if (elapsed >= DateUtils.WEEK_IN_MILLIS) {
            return android.text.format.DateFormat.getMediumDateFormat(context).format(new Date(timestamp));
        }

        Direction direction = timestamp <= now ? Direction.LAST : Direction.NEXT;
        RelativeDateTimeFormatter formatter = RelativeDateTimeFormatter.getInstance(locale(context));
        if (elapsed < DateUtils.HOUR_IN_MILLIS) {
            return formatter.format(elapsed / DateUtils.MINUTE_IN_MILLIS, direction, RelativeUnit.MINUTES);
        }
        if (elapsed < DateUtils.DAY_IN_MILLIS) {
            return formatter.format(elapsed / DateUtils.HOUR_IN_MILLIS, direction, RelativeUnit.HOURS);
        }

        ZoneId zone = ZoneId.systemDefault();
        long days = Math.abs(ChronoUnit.DAYS.between(Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate(),
            Instant.ofEpochMilli(now).atZone(zone).toLocalDate()));
        if (days <= 1) {
            Direction day = days == 0 ? Direction.THIS : direction;
            return formatter.format(day, RelativeDateTimeFormatter.AbsoluteUnit.DAY);
        }
        if (days == 2) {
            Direction twoDays = timestamp <= now ? Direction.LAST_2 : Direction.NEXT_2;
            String description = formatter.format(twoDays, RelativeDateTimeFormatter.AbsoluteUnit.DAY);
            if (description != null) return description;
        }
        return formatter.format(days, direction, RelativeUnit.DAYS);
    }

    private static Locale locale(Context context) {
        return context.getResources().getConfiguration().getLocales().get(0);
    }
}
