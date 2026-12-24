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
#   public static List rows(Context c, List own) {
#       try {
#           String all = Settings.Global.getString(c.getContentResolver(), "f25_hide");
#           if (all == null) return own;
#           ArrayList r = new ArrayList(own);
#           Collections.addAll(r, all.substring(1).split(","));
#           return r;
#       } catch (Throwable e) { return own; }
#   }
#
# Settings also switches some of its own pages on and off each time it is opened (Wi-Fi, data usage, casting), and so it would
# open again what f25ed.sh has closed. The pages in the global setting f25_off (",.Settings$WifiSettingsActivity,...") it
# has to leave alone. turn is called instead of PackageManager.setComponentEnabledSetting. Java equivalent:
#
#   public static void turn(PackageManager pm, ComponentName c, int state, int flags) {
#       if (state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) try {
#           String off = Settings.Global.getString(ActivityThread.currentApplication().getContentResolver(), "f25_off");
#           if (off != null && off.contains(",".concat(c.getShortClassName()).concat(","))) return;
#       } catch (Throwable e) { }
#       pm.setComponentEnabledSetting(c, state, flags);
#   }
#
# The lists of apps in Settings ask Android for hidden apps too: one that was ever updated is in "All apps", the others after
# "Show system". Every list of apps goes through apps, which leaves out the hidden ones, and those that cannot be hidden but
# are named in f25_hide (",app:com.google.android.gms,"). Java equivalent:
#
#   public static List apps(List all) {
#       try {
#           String hide = Settings.Global.getString(ActivityThread.currentApplication().getContentResolver(), "f25_hide");
#           ArrayList r = new ArrayList();
#           for (Object o : all) {
#               Object a = o instanceof PackageInfo ? ((PackageInfo) o).applicationInfo : o;
#               if (a instanceof ApplicationInfo) {
#                   if ((((ApplicationInfo) a).privateFlags & ApplicationInfo.PRIVATE_FLAG_HIDDEN) != 0) continue;
#                   if (hide != null && hide.contains(",app:".concat(((ApplicationInfo) a).packageName).concat(","))) continue;
#               }
#               r.add(o);
#           }
#           return r.size() == all.size() ? all : r;
#       } catch (Throwable e) { return all; }
#   }
#
# A page may be asked for by its class too, which no switched off entry stops: the search of the settings does it, and so do
# rows of other pages. All of them end in SettingsActivity.switchToFragment, and there closed is asked first. The beginnings of
# the class names that are closed are in the global setting f25_pages (",com.android.settings.wifi.,..."); the search is not
# told about these pages at all (pages). Java equivalent:
#
#   private static boolean shut(String page) {
#       for (String p : all("f25_pages").split(",")) if (!p.isEmpty() && page.startsWith(p)) return true;
#       return false;
#   }
#   public static boolean closed(Activity a, String page) {
#       try { if (!shut(page)) return false; } catch (Throwable e) { return false; }
#       a.finish();
#       return true;
#   }
#   public static Collection pages(Collection all) {
#       try {
#           ArrayList r = new ArrayList();
#           for (Object o : all) if (!shut(((SearchIndexableData) o).getTargetClass().getName())) r.add(o);
#           return r;
#       } catch (Throwable e) { return all; }
#   }
#
# The page with the SIMs is not made of rows that have keys. Its switch of the mobile data, the choice of a SIM for the data
# (dataSim), and what the search knows of the page of a SIM (found) ask by themselves. Java equivalent:
#
#   private static boolean listed(String key) { return all("f25_hide").contains("," + key + ","); }
#   public static boolean nodata() { try { return listed("mobile_data_enable"); } catch (Throwable e) { return false; } }
#   public static void dataSim(...) { if (!nodata()) CreatePrimarySimListPreference(...); }
#   public static MobileNetworkSettingsSearchResult found(MobileNetworkSettingsSearchResult r) {
#       try { return listed(r.getKey()) ? null : r; } catch (Throwable e) { return r; }
#   }
#
# Some rows are not a page's own (Google's rows on our pages, the new kind of page): the search gets them as a table, with the key in
# column 12 (SearchIndexablesContract.COLUMN_INDEX_RAW_KEY). The keys of the new kind are "CS:page/row".
#
#   public static Cursor rest(Cursor c) {
#       MatrixCursor m = new MatrixCursor(c.getColumnNames());
#       while (c.moveToNext()) if (!listed(key without its page)) m.addRow(the same values);
#       return m;
#   }
#
# A button that is no row (the picture at the top of the first page) may still ask for a page that is switched off, and Android
# answers with an exception that closes Settings. All pages are asked for through ComponentActivity.startActivityForResult;
# where pages are switched off, such a button does nothing. Only what a finger asked for, though: Settings itself first tries a
# page for large screens when another app opens one of its pages, and has to hear that it is not there, to open its own.
#
#   public static void lost(ActivityNotFoundException e) {
#       try {
#           if (!all("f25_off").isEmpty())
#               for (StackTraceElement at : e.getStackTrace()) if (at.getClassName().startsWith("android.view.View")) return;
#       } catch (Throwable t) { }
#       throw e;
#   }
#
# The row of the networks on the first page says "Mobile, Wi-Fi, hotspot". Where only the SIM is left on its page, it says so:
#
#   public static String line(String own) {
#       try { if (!nodata() || !shut("com.android.settings.wifi.")) return own; } catch (Throwable e) { return own; }
#       return Locale.getDefault().getLanguage() is Hebrew ? "כרטיס SIM, מצב טיסה" : "SIM, airplane mode";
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

.method public static rows(Landroid/content/Context;Ljava/util/List;)Ljava/util/List;
    .locals 3

    :try_start
    invoke-virtual {p0}, Landroid/content/Context;->getContentResolver()Landroid/content/ContentResolver;
    move-result-object v0
    const-string v1, "f25_hide"
    invoke-static {v0, v1}, Landroid/provider/Settings$Global;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :own

    new-instance v1, Ljava/util/ArrayList;
    invoke-direct {v1, p1}, Ljava/util/ArrayList;-><init>(Ljava/util/Collection;)V

    const/4 v2, 0x1
    invoke-virtual {v0, v2}, Ljava/lang/String;->substring(I)Ljava/lang/String;
    move-result-object v0
    const-string v2, ","
    invoke-virtual {v0, v2}, Ljava/lang/String;->split(Ljava/lang/String;)[Ljava/lang/String;
    move-result-object v0
    invoke-static {v1, v0}, Ljava/util/Collections;->addAll(Ljava/util/Collection;[Ljava/lang/Object;)Z
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken
    return-object v1

    :broken
    move-exception v0
    :own
    return-object p1
.end method

.method public static apps(Ljava/util/List;)Ljava/util/List;
    .locals 7

    :try_start
    invoke-static {}, Landroid/app/ActivityThread;->currentApplication()Landroid/app/Application;
    move-result-object v0
    invoke-virtual {v0}, Landroid/app/Application;->getContentResolver()Landroid/content/ContentResolver;
    move-result-object v0
    const-string v1, "f25_hide"
    invoke-static {v0, v1}, Landroid/provider/Settings$Global;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0

    new-instance v1, Ljava/util/ArrayList;
    invoke-direct {v1}, Ljava/util/ArrayList;-><init>()V
    invoke-interface {p0}, Ljava/util/List;->iterator()Ljava/util/Iterator;
    move-result-object v2

    :next
    invoke-interface {v2}, Ljava/util/Iterator;->hasNext()Z
    move-result v3
    if-eqz v3, :end
    invoke-interface {v2}, Ljava/util/Iterator;->next()Ljava/lang/Object;
    move-result-object v3
    move-object v4, v3
    instance-of v5, v4, Landroid/content/pm/PackageInfo;
    if-eqz v5, :app
    check-cast v4, Landroid/content/pm/PackageInfo;
    iget-object v4, v4, Landroid/content/pm/PackageInfo;->applicationInfo:Landroid/content/pm/ApplicationInfo;

    :app
    instance-of v5, v4, Landroid/content/pm/ApplicationInfo;
    if-eqz v5, :keep
    check-cast v4, Landroid/content/pm/ApplicationInfo;
    iget v5, v4, Landroid/content/pm/ApplicationInfo;->privateFlags:I
    and-int/lit8 v5, v5, 0x1
    if-nez v5, :next
    if-eqz v0, :keep
    iget-object v4, v4, Landroid/content/pm/ApplicationInfo;->packageName:Ljava/lang/String;
    const-string v5, ",app:"
    invoke-virtual {v5, v4}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v4
    const-string v5, ","
    invoke-virtual {v4, v5}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v4
    invoke-virtual {v0, v4}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v6
    if-nez v6, :next

    :keep
    invoke-virtual {v1, v3}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z
    goto :next

    :end
    invoke-virtual {v1}, Ljava/util/ArrayList;->size()I
    move-result v3
    invoke-interface {p0}, Ljava/util/List;->size()I
    move-result v4
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken
    if-eq v3, v4, :all
    return-object v1

    :broken
    move-exception v0
    :all
    return-object p0
.end method

.method public static turn(Landroid/content/pm/PackageManager;Landroid/content/ComponentName;II)V
    .locals 3

    const/4 v0, 0x2
    if-eq p2, v0, :go

    :try_start
    invoke-static {}, Landroid/app/ActivityThread;->currentApplication()Landroid/app/Application;
    move-result-object v0
    invoke-virtual {v0}, Landroid/app/Application;->getContentResolver()Landroid/content/ContentResolver;
    move-result-object v0
    const-string v1, "f25_off"
    invoke-static {v0, v1}, Landroid/provider/Settings$Global;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :go

    invoke-virtual {p1}, Landroid/content/ComponentName;->getShortClassName()Ljava/lang/String;
    move-result-object v1
    const-string v2, ","
    invoke-virtual {v2, v1}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    invoke-virtual {v1, v2}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    invoke-virtual {v0, v1}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v0
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken
    if-eqz v0, :go
    return-void

    :broken
    move-exception v0
    :go
    invoke-virtual {p0, p1, p2, p3}, Landroid/content/pm/PackageManager;->setComponentEnabledSetting(Landroid/content/ComponentName;II)V
    return-void
.end method

# the value of a global setting; it throws where there is none, and every caller takes that for "nothing is blocked"
.method private static all(Ljava/lang/String;)Ljava/lang/String;
    .locals 1

    invoke-static {}, Landroid/app/ActivityThread;->currentApplication()Landroid/app/Application;
    move-result-object v0
    invoke-virtual {v0}, Landroid/app/Application;->getContentResolver()Landroid/content/ContentResolver;
    move-result-object v0
    invoke-static {v0, p0}, Landroid/provider/Settings$Global;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    return-object v0
.end method

.method private static shut(Ljava/lang/String;)Z
    .locals 4

    const-string v0, "f25_pages"
    invoke-static {v0}, Lorg/f25/heb/X;->all(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :no
    const-string v1, ","
    invoke-virtual {v0, v1}, Ljava/lang/String;->split(Ljava/lang/String;)[Ljava/lang/String;
    move-result-object v0
    array-length v1, v0

    :next
    add-int/lit8 v1, v1, -0x1
    if-ltz v1, :no
    aget-object v2, v0, v1
    invoke-virtual {v2}, Ljava/lang/String;->isEmpty()Z
    move-result v3
    if-nez v3, :next
    invoke-virtual {p0, v2}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
    move-result v3
    if-eqz v3, :next
    const/4 v0, 0x1
    return v0

    :no
    const/4 v0, 0x0
    return v0
.end method

.method public static closed(Landroid/app/Activity;Ljava/lang/String;)Z
    .locals 1

    :try_start
    invoke-static {p1}, Lorg/f25/heb/X;->shut(Ljava/lang/String;)Z
    move-result v0
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken
    if-eqz v0, :no
    invoke-virtual {p0}, Landroid/app/Activity;->finish()V
    const/4 v0, 0x1
    return v0

    :broken
    move-exception v0
    :no
    const/4 v0, 0x0
    return v0
.end method

.method public static pages(Ljava/util/Collection;)Ljava/util/Collection;
    .locals 5

    :try_start
    new-instance v0, Ljava/util/ArrayList;
    invoke-direct {v0}, Ljava/util/ArrayList;-><init>()V
    invoke-interface {p0}, Ljava/util/Collection;->iterator()Ljava/util/Iterator;
    move-result-object v1

    :next
    invoke-interface {v1}, Ljava/util/Iterator;->hasNext()Z
    move-result v2
    if-eqz v2, :end
    invoke-interface {v1}, Ljava/util/Iterator;->next()Ljava/lang/Object;
    move-result-object v2
    move-object v3, v2
    check-cast v3, Lcom/android/settingslib/search/SearchIndexableData;
    invoke-virtual {v3}, Lcom/android/settingslib/search/SearchIndexableData;->getTargetClass()Ljava/lang/Class;
    move-result-object v3
    invoke-virtual {v3}, Ljava/lang/Class;->getName()Ljava/lang/String;
    move-result-object v3
    invoke-static {v3}, Lorg/f25/heb/X;->shut(Ljava/lang/String;)Z
    move-result v4
    if-nez v4, :next
    invoke-virtual {v0, v2}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z
    goto :next
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken

    :end
    return-object v0

    :broken
    move-exception v0
    return-object p0
.end method

.method private static listed(Ljava/lang/String;)Z
    .locals 2

    const-string v0, "f25_hide"
    invoke-static {v0}, Lorg/f25/heb/X;->all(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :no
    const-string v1, ","
    invoke-virtual {v1, p0}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object p0
    invoke-virtual {p0, v1}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object p0
    invoke-virtual {v0, p0}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v0
    return v0

    :no
    const/4 v0, 0x0
    return v0
.end method

.method public static nodata()Z
    .locals 1

    :try_start
    const-string v0, "mobile_data_enable"
    invoke-static {v0}, Lorg/f25/heb/X;->listed(Ljava/lang/String;)Z
    move-result v0
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken
    return v0

    :broken
    move-exception v0
    const/4 v0, 0x0
    return v0
.end method

.method public static dataSim(Ljava/lang/String;Ljava/util/List;Landroidx/compose/runtime/MutableIntState;Landroidx/compose/ui/graphics/vector/ImageVector;Lkotlin/jvm/functions/Function1;Landroidx/compose/runtime/Composer;I)V
    .locals 1

    invoke-static {}, Lorg/f25/heb/X;->nodata()Z
    move-result v0
    if-nez v0, :no
    invoke-static/range {p0 .. p6}, Lcom/android/settings/spa/network/SimOnboardingPrimarySimKt;->CreatePrimarySimListPreference(Ljava/lang/String;Ljava/util/List;Landroidx/compose/runtime/MutableIntState;Landroidx/compose/ui/graphics/vector/ImageVector;Lkotlin/jvm/functions/Function1;Landroidx/compose/runtime/Composer;I)V

    :no
    return-void
.end method

.method public static found(Lcom/android/settings/network/telephony/MobileNetworkSettingsSearchIndex$MobileNetworkSettingsSearchResult;)Lcom/android/settings/network/telephony/MobileNetworkSettingsSearchIndex$MobileNetworkSettingsSearchResult;
    .locals 1

    if-eqz p0, :own
    :try_start
    invoke-virtual {p0}, Lcom/android/settings/network/telephony/MobileNetworkSettingsSearchIndex$MobileNetworkSettingsSearchResult;->getKey()Ljava/lang/String;
    move-result-object v0
    invoke-static {v0}, Lorg/f25/heb/X;->listed(Ljava/lang/String;)Z
    move-result v0
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken
    if-eqz v0, :own
    const/4 p0, 0x0
    return-object p0

    :broken
    move-exception v0
    :own
    return-object p0
.end method

.method public static line(Ljava/lang/String;)Ljava/lang/String;
    .locals 2

    :try_start
    invoke-static {}, Lorg/f25/heb/X;->nodata()Z
    move-result v0
    if-eqz v0, :own
    const-string v0, "com.android.settings.wifi."
    invoke-static {v0}, Lorg/f25/heb/X;->shut(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :own
    invoke-static {}, Ljava/util/Locale;->getDefault()Ljava/util/Locale;
    move-result-object v0
    invoke-virtual {v0}, Ljava/util/Locale;->getLanguage()Ljava/lang/String;
    move-result-object v0
    const-string v1, "iw,he"
    invoke-virtual {v1, v0}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v0
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken
    if-eqz v0, :other
    const-string p0, "\u05db\u05e8\u05d8\u05d9\u05e1 SIM, \u05de\u05e6\u05d1 \u05d8\u05d9\u05e1\u05d4"
    return-object p0

    :other
    const-string p0, "SIM, airplane mode"
    return-object p0

    :broken
    move-exception v0
    :own
    return-object p0
.end method

.method public static rest(Landroid/database/Cursor;)Landroid/database/Cursor;
    .locals 6

    :try_start
    new-instance v0, Landroid/database/MatrixCursor;
    invoke-interface {p0}, Landroid/database/Cursor;->getColumnNames()[Ljava/lang/String;
    move-result-object v1
    invoke-direct {v0, v1}, Landroid/database/MatrixCursor;-><init>([Ljava/lang/String;)V
    array-length v1, v1
    const/4 v2, -0x1
    invoke-interface {p0, v2}, Landroid/database/Cursor;->moveToPosition(I)Z

    :next
    invoke-interface {p0}, Landroid/database/Cursor;->moveToNext()Z
    move-result v2
    if-eqz v2, :end
    const/16 v2, 0xc
    invoke-interface {p0, v2}, Landroid/database/Cursor;->getString(I)Ljava/lang/String;
    move-result-object v2
    if-eqz v2, :keep
    const/16 v3, 0x2f
    invoke-virtual {v2, v3}, Ljava/lang/String;->lastIndexOf(I)I
    move-result v3
    add-int/lit8 v3, v3, 0x1
    invoke-virtual {v2, v3}, Ljava/lang/String;->substring(I)Ljava/lang/String;
    move-result-object v2
    invoke-static {v2}, Lorg/f25/heb/X;->listed(Ljava/lang/String;)Z
    move-result v2
    if-nez v2, :next

    :keep
    new-array v2, v1, [Ljava/lang/Object;
    const/4 v3, 0x0

    :column
    if-ge v3, v1, :row
    invoke-interface {p0, v3}, Landroid/database/Cursor;->getType(I)I
    move-result v4
    const/4 v5, 0x1
    if-eq v4, v5, :number
    const/4 v5, 0x4
    if-eq v4, v5, :bytes
    invoke-interface {p0, v3}, Landroid/database/Cursor;->getString(I)Ljava/lang/String;
    move-result-object v4
    goto :put

    :number
    invoke-interface {p0, v3}, Landroid/database/Cursor;->getInt(I)I
    move-result v4
    invoke-static {v4}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
    move-result-object v4
    goto :put

    :bytes
    invoke-interface {p0, v3}, Landroid/database/Cursor;->getBlob(I)[B
    move-result-object v4

    :put
    aput-object v4, v2, v3
    add-int/lit8 v3, v3, 0x1
    goto :column

    :row
    invoke-virtual {v0, v2}, Landroid/database/MatrixCursor;->addRow([Ljava/lang/Object;)V
    goto :next
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken

    :end
    return-object v0

    :broken
    move-exception v0
    return-object p0
.end method

.method public static lost(Landroid/content/ActivityNotFoundException;)V
    .locals 5

    :try_start
    const-string v0, "f25_off"
    invoke-static {v0}, Lorg/f25/heb/X;->all(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    invoke-virtual {v0}, Ljava/lang/String;->isEmpty()Z
    move-result v0
    if-nez v0, :no

    invoke-virtual {p0}, Landroid/content/ActivityNotFoundException;->getStackTrace()[Ljava/lang/StackTraceElement;
    move-result-object v0
    array-length v1, v0
    const/4 v2, 0x0

    :next
    if-ge v2, v1, :no
    aget-object v3, v0, v2
    invoke-virtual {v3}, Ljava/lang/StackTraceElement;->getClassName()Ljava/lang/String;
    move-result-object v3
    const-string v4, "android.view.View"
    invoke-virtual {v3, v4}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
    move-result v3
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :broken
    if-nez v3, :touched
    add-int/lit8 v2, v2, 0x1
    goto :next

    :touched
    return-void

    :broken
    move-exception v0
    :no
    throw p0
.end method
