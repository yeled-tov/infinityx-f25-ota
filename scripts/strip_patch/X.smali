.class public final Lorg/f25/heb/X;
.super Ljava/lang/Object;
.source "X.smali"

# Injected into Settings: a row whose key is in the global setting f25_hide (",internet_settings,tether_settings,") is not
# there - on every page (Preference.isVisible asks hidden) and in the search (rows adds them to the keys that Settings
# itself leaves out). f25ed.sh writes the list, by what is blocked in this phone. Java equivalent:
#
#   public static boolean hidden(Preference p) {
#       try {
#           String k = p.getKey();
#           if (k == null) return false;
#           String all = Settings.Global.getString(p.getContext().getContentResolver(), "f25_hide");   // Android caches it
#           return all != null && all.contains(",".concat(k).concat(","));
#       } catch (Throwable e) { return false; }                                  // never break the settings
#   }
#   public static void rows(Context c, MatrixCursor m) {
#       try {
#           String all = Settings.Global.getString(c.getContentResolver(), "f25_hide");
#           if (all == null) return;
#           for (String k : all.split(",")) if (k.length() > 0) m.newRow().add(k);
#       } catch (Throwable e) { }
#   }

.method public static hidden(Landroidx/preference/Preference;)Z
    .locals 3

    :try_start
    invoke-virtual {p0}, Landroidx/preference/Preference;->getKey()Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :no

    invoke-virtual {p0}, Landroidx/preference/Preference;->getContext()Landroid/content/Context;
    move-result-object v1
    invoke-virtual {v1}, Landroid/content/Context;->getContentResolver()Landroid/content/ContentResolver;
    move-result-object v1
    const-string v2, "f25_hide"
    invoke-static {v1, v2}, Landroid/provider/Settings$Global;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    if-eqz v1, :no

    const-string v2, ","
    invoke-virtual {v2, v0}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    invoke-virtual {v0, v2}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    invoke-virtual {v1, v0}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v0
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken
    return v0

    :broken
    move-exception v0
    :no
    const/4 v0, 0x0
    return v0
.end method

.method public static rows(Landroid/content/Context;Landroid/database/MatrixCursor;)V
    .locals 5

    :try_start
    invoke-virtual {p0}, Landroid/content/Context;->getContentResolver()Landroid/content/ContentResolver;
    move-result-object v0
    const-string v1, "f25_hide"
    invoke-static {v0, v1}, Landroid/provider/Settings$Global;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :end

    const-string v1, ","
    invoke-virtual {v0, v1}, Ljava/lang/String;->split(Ljava/lang/String;)[Ljava/lang/String;
    move-result-object v0
    array-length v1, v0
    const/4 v2, 0x0

    :next
    if-ge v2, v1, :end
    aget-object v3, v0, v2
    invoke-virtual {v3}, Ljava/lang/String;->length()I
    move-result v4
    if-eqz v4, :skip
    invoke-virtual {p1}, Landroid/database/MatrixCursor;->newRow()Landroid/database/MatrixCursor$RowBuilder;
    move-result-object v4
    invoke-virtual {v4, v3}, Landroid/database/MatrixCursor$RowBuilder;->add(Ljava/lang/Object;)Landroid/database/MatrixCursor$RowBuilder;
    :skip
    add-int/lit8 v2, v2, 0x1
    goto :next
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken

    :broken
    move-exception v0
    :end
    return-void
.end method
