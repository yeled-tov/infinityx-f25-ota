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
