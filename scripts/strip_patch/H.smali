.class public final Lorg/f25/heb/H;
.super Ljava/lang/Object;
.source "H.smali"

# Injected into the launcher and SystemUI (same dex as the patched code): appends today's Hebrew date + parasha to a
# freshly formatted date string. The F25 app publishes a table of the coming days in secure setting f25_hebtable,
# "2026-12-22=<text>;2026-12-23=<text>;", or "2026-12-22=<text>|16:41|<text from sunset on>;" when the user wants the
# Hebrew date to change at sunset - looking today up here means the text can never lag behind the date next to
# it (no midnight or sunset job to miss), and a table that ran out shows nothing instead of a wrong date. Java equivalent:
#
#   public static String s(Context ctx, String base, int which) {
#       try {
#           ContentResolver cr = ctx.getContentResolver();
#           if (Settings.Secure.getInt(cr, which == 1 ? "f25_hebdate_lock" : "f25_hebdate_home", 0) != 1) return base;
#           String t = Settings.Secure.getString(cr, "f25_hebtable");
#           String key = LocalDate.now().toString().concat("=");
#           int i = t.indexOf(key);
#           if (i < 0) return base;
#           i += key.length();
#           t = t.substring(i, t.indexOf(";", i));
#           i = t.indexOf("|");
#           if (i >= 0) {                                    // LocalTime prints "16:41:07.123", so text order = time order
#               if (LocalTime.now().toString().compareTo(t.substring(i + 1, i + 6)) >= 0) t = t.substring(i + 7);
#               else t = t.substring(0, i);
#           }
#           return base.concat(" \u00b7 ").concat(t);
#       } catch (Throwable e) { return base; }   // never break the strip
#   }

.method public static s(Landroid/content/Context;Ljava/lang/String;I)Ljava/lang/String;
    .locals 4

    :try_start
    invoke-virtual {p0}, Landroid/content/Context;->getContentResolver()Landroid/content/ContentResolver;
    move-result-object v0

    const-string v1, "f25_hebdate_home"
    if-eqz p2, :gate
    const-string v1, "f25_hebdate_lock"
    :gate
    const/4 v2, 0x0
    invoke-static {v0, v1, v2}, Landroid/provider/Settings$Secure;->getInt(Landroid/content/ContentResolver;Ljava/lang/String;I)I
    move-result v1
    const/4 v2, 0x1
    if-ne v1, v2, :plain

    const-string v1, "f25_hebtable"
    invoke-static {v0, v1}, Landroid/provider/Settings$Secure;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0

    invoke-static {}, Ljava/time/LocalDate;->now()Ljava/time/LocalDate;
    move-result-object v1
    invoke-virtual {v1}, Ljava/time/LocalDate;->toString()Ljava/lang/String;
    move-result-object v1
    const-string v2, "="
    invoke-virtual {v1, v2}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1

    invoke-virtual {v0, v1}, Ljava/lang/String;->indexOf(Ljava/lang/String;)I
    move-result v2
    if-ltz v2, :plain
    invoke-virtual {v1}, Ljava/lang/String;->length()I
    move-result v1
    add-int/2addr v2, v1

    const-string v1, ";"
    invoke-virtual {v0, v1, v2}, Ljava/lang/String;->indexOf(Ljava/lang/String;I)I
    move-result v3
    invoke-virtual {v0, v2, v3}, Ljava/lang/String;->substring(II)Ljava/lang/String;
    move-result-object v0

    const-string v1, "|"
    invoke-virtual {v0, v1}, Ljava/lang/String;->indexOf(Ljava/lang/String;)I
    move-result v3
    if-ltz v3, :chosen
    add-int/lit8 v1, v3, 0x1
    add-int/lit8 v2, v3, 0x6
    invoke-virtual {v0, v1, v2}, Ljava/lang/String;->substring(II)Ljava/lang/String;
    move-result-object v1
    invoke-static {}, Ljava/time/LocalTime;->now()Ljava/time/LocalTime;
    move-result-object v2
    invoke-virtual {v2}, Ljava/time/LocalTime;->toString()Ljava/lang/String;
    move-result-object v2
    invoke-virtual {v2, v1}, Ljava/lang/String;->compareTo(Ljava/lang/String;)I
    move-result v1
    if-ltz v1, :before
    add-int/lit8 v3, v3, 0x7
    invoke-virtual {v0, v3}, Ljava/lang/String;->substring(I)Ljava/lang/String;
    move-result-object v0
    goto :chosen
    :before
    const/4 v1, 0x0
    invoke-virtual {v0, v1, v3}, Ljava/lang/String;->substring(II)Ljava/lang/String;
    move-result-object v0
    :chosen

    const-string v1, " \u00b7 "
    invoke-virtual {p1, v1}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    invoke-virtual {v1, v0}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    :try_end
    .catchall {:try_start .. :try_end} :failed

    return-object v0

    :failed
    move-exception v0

    :plain
    return-object p1
.end method
