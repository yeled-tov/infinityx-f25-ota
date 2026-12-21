.class public final Lorg/f25/heb/H;
.super Ljava/lang/Object;
.source "H.smali"

# Injected into the launcher and SystemUI (same dex as the patched date view) so the at-a-glance date line can
# show the Hebrew date + parasha the F25 app publishes into secure settings. Java equivalent:
#
#   public static CharSequence d(Context ctx, CharSequence base, int which) {
#       try {
#           if (ctx == null) return base;
#           ContentResolver cr = ctx.getContentResolver();
#           String gate = (which == 1) ? "f25_hebdate_lock" : "f25_hebdate_home";
#           if (Settings.Secure.getInt(cr, gate, 0) != 1) return base;
#           String date = Settings.Secure.getString(cr, "f25_hebdate");
#           if (date == null || date.length() == 0) return base;
#           StringBuilder sb = new StringBuilder();
#           if (base != null) sb.append(base);
#           if (sb.length() > 0) sb.append("  \u00b7  ");
#           sb.append(date);
#           String p = Settings.Secure.getString(cr, "f25_hebparsha");
#           if (p != null && p.length() > 0) sb.append("  \u00b7  ").append(p);
#           return sb.toString();
#       } catch (Throwable t) { return base; }   // never break the strip
#   }

.method public static d(Landroid/content/Context;Ljava/lang/CharSequence;I)Ljava/lang/CharSequence;
    .locals 4

    :try_start
    if-nez p0, :ctx_ok
    return-object p1

    :ctx_ok
    invoke-virtual {p0}, Landroid/content/Context;->getContentResolver()Landroid/content/ContentResolver;
    move-result-object v0

    const/4 v1, 0x1
    if-ne p2, v1, :home
    const-string v1, "f25_hebdate_lock"
    goto :gate_set
    :home
    const-string v1, "f25_hebdate_home"
    :gate_set

    const/4 v2, 0x0
    invoke-static {v0, v1, v2}, Landroid/provider/Settings$Secure;->getInt(Landroid/content/ContentResolver;Ljava/lang/String;I)I
    move-result v1
    const/4 v2, 0x1
    if-eq v1, v2, :enabled
    return-object p1

    :enabled
    const-string v1, "f25_hebdate"
    invoke-static {v0, v1}, Landroid/provider/Settings$Secure;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    if-eqz v1, :nodate
    invoke-virtual {v1}, Ljava/lang/String;->length()I
    move-result v2
    if-nez v2, :havedate
    :nodate
    return-object p1

    :havedate
    new-instance v2, Ljava/lang/StringBuilder;
    invoke-direct {v2}, Ljava/lang/StringBuilder;-><init>()V
    if-eqz p1, :skipbase
    invoke-virtual {v2, p1}, Ljava/lang/StringBuilder;->append(Ljava/lang/CharSequence;)Ljava/lang/StringBuilder;
    :skipbase
    invoke-virtual {v2}, Ljava/lang/StringBuilder;->length()I
    move-result v3
    if-lez v3, :skipsep
    const-string v3, "  \u00b7  "
    invoke-virtual {v2, v3}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    :skipsep
    invoke-virtual {v2, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    const-string v1, "f25_hebparsha"
    invoke-static {v0, v1}, Landroid/provider/Settings$Secure;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :noparsha
    invoke-virtual {v0}, Ljava/lang/String;->length()I
    move-result v1
    if-lez v1, :noparsha
    const-string v1, "  \u00b7  "
    invoke-virtual {v2, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    invoke-virtual {v2, v0}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    :noparsha
    invoke-virtual {v2}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;
    move-result-object v0
    :try_end
    return-object v0

    :catch
    move-exception v0
    return-object p1

    .catchall {:try_start .. :try_end} :catch
.end method
