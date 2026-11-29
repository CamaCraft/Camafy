package net.camacraft.camafy.economy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A price: an amount and the currency it is in (0.1.135). Every cost a mod reads from its config is one, so a server
 * can price anything in any currency its economy keeps (CraftCoins earned by playing, CamaCoins bought on the
 * network's store); an empty currency is the economy's own ({@link Economy#mainCurrency}), which is what every price
 * written before currencies means.
 *
 * <p>In a JSON file a price is a number ({@code 250}), a text ({@code "250"}, {@code "250 camacoins"}) or an object
 * ({@code {"amount": 250, "currency": "camacoins"}}); in a TOML config an amount key with a currency key beside it.
 * {@link Economy#charge} and {@link Economy#pay} take one.
 */
public record Price(long amount, String currency) {
    private static final Pattern TEXT = Pattern.compile("\\s*([0-9][0-9,_']*)\\s*([A-Za-z][A-Za-z0-9_]*)?\\s*");
    private static final Pattern ID = Pattern.compile("[a-z0-9_]{0,32}");
    // after the patterns: its constructor uses ID
    public static final Price FREE = new Price(0, "");

    public Price {
        amount = Math.max(0, amount);
        currency = normalize(currency);
    }

    public static Price of(long amount) {
        return new Price(amount, "");
    }

    public static Price of(long amount, @Nullable String currency) {
        return new Price(amount, currency);
    }

    /** A currency id as stored: lower case, {@code ""} for the economy's own; anything that can't be an id is {@code ""}. */
    public static String normalize(@Nullable String currency) {
        if (currency == null) return "";
        String c = currency.trim().toLowerCase(Locale.ROOT);
        return ID.matcher(c).matches() ? c : "";
    }

    public boolean free() {
        return amount <= 0;
    }

    /** Whether it is in the economy's own currency. */
    public boolean main() {
        return Economy.isMain(currency);
    }

    /** The same currency, another amount (a count of units, a discount). */
    public Price times(long units) {
        return new Price(Math.multiplyExact(amount, Math.max(0, units)), currency);
    }

    public Price withAmount(long amount) {
        return new Price(amount, currency);
    }

    /** {@code 1,250 CraftCoins}. */
    public String format() {
        return Economy.format(amount, currency);
    }

    /** As a file holds it: a number in the economy's own currency, else {@code {"amount", "currency"}}. */
    public JsonElement toJson() {
        if (currency.isEmpty()) return new JsonPrimitive(amount);
        JsonObject o = new JsonObject();
        o.addProperty("amount", amount);
        o.addProperty("currency", currency);
        return o;
    }

    /**
     * A price from a file: a number, a text or an object; {@code currency} is used when it names none (a file's
     * {@code "currency"} beside its prices). Null (and a line in {@code problems}) when it can't be read.
     */
    @Nullable
    public static Price parse(@Nullable JsonElement e, @Nullable String currency, List<String> problems) {
        if (e == null || e.isJsonNull()) return null;
        try {
            if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                long amount = o.has("amount") ? o.get("amount").getAsLong() : 0;
                String c = o.has("currency") ? o.get("currency").getAsString() : currency;
                if (amount < 0) throw new IllegalArgumentException();
                return new Price(amount, c);
            }
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
                long amount = e.getAsLong();
                if (amount < 0) throw new IllegalArgumentException();
                return new Price(amount, currency);
            }
            Price p = parse(e.getAsString(), currency);
            if (p != null) return p;
        } catch (RuntimeException ignored) {
            // told below
        }
        problems.add("a price is a number (250), a text (\"250 camacoins\") or {\"amount\": 250, \"currency\": \"camacoins\"}, not " + e);
        return null;
    }

    /** {@code "250"}, {@code "250 camacoins"}, {@code "1,000 craftcoins"}; null when it is none. */
    @Nullable
    public static Price parse(@Nullable String text, @Nullable String currency) {
        if (text == null) return null;
        Matcher m = TEXT.matcher(text);
        if (!m.matches()) return null;
        try {
            long amount = Long.parseLong(m.group(1).replaceAll("[,_']", ""));
            return new Price(amount, m.group(2) != null ? m.group(2) : currency);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public String toString() {
        return amount + (currency.isEmpty() ? "" : " " + currency);
    }
}
