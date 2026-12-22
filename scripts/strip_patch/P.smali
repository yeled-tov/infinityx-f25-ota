.class public final Lorg/f25/heb/P;
.super Ljava/lang/Object;
.source "P.smali"

# Injected into the launcher: adds "Custom settings" (HomeSettingsActivity of the F25 app) at the end of the launcher's
# own settings list. Title, summary and picture come from that activity, so this code holds no texts of its own, and
# without the F25 app the list simply stays as it was. Java equivalent:
#
#   public static void add(PreferenceScreen screen) {
#       try {
#           Context ctx = screen.getContext();
#           PackageManager pm = ctx.getPackageManager();
#           ComponentName cn = new ComponentName("org.f25.settings", "org.f25.settings.HomeSettingsActivity");
#           ActivityInfo ai = pm.getActivityInfo(cn, PackageManager.GET_META_DATA);
#           Preference p = new Preference(ctx);
#           p.setKey("f25_custom");
#           p.setTitle(ai.loadLabel(pm));
#           p.setSummary(pm.getText(cn.getPackageName(), ai.metaData.getInt("com.android.settings.summary"), ai.applicationInfo));
#           p.setIntent(new Intent().setComponent(cn));
#           Drawable d = pm.getDrawable(cn.getPackageName(), ai.icon, ai.applicationInfo).mutate();
#           d.applyTheme(ctx.getTheme());              // its tint is a theme colour, like the launcher's own icons
#           p.setIcon(d);
#           screen.addPreference(p);
#       } catch (Throwable e) { }                      // never break the settings screen
#   }

.method public static add(Landroidx/preference/PreferenceScreen;)V
    .locals 9

    :try_start
    invoke-virtual {p0}, Landroidx/preference/Preference;->getContext()Landroid/content/Context;
    move-result-object v0
    invoke-virtual {v0}, Landroid/content/Context;->getPackageManager()Landroid/content/pm/PackageManager;
    move-result-object v1

    new-instance v2, Landroid/content/ComponentName;
    const-string v3, "org.f25.settings"
    const-string v4, "org.f25.settings.HomeSettingsActivity"
    invoke-direct {v2, v3, v4}, Landroid/content/ComponentName;-><init>(Ljava/lang/String;Ljava/lang/String;)V

    const/16 v4, 0x80
    invoke-virtual {v1, v2, v4}, Landroid/content/pm/PackageManager;->getActivityInfo(Landroid/content/ComponentName;I)Landroid/content/pm/ActivityInfo;
    move-result-object v4
    iget-object v5, v4, Landroid/content/pm/ComponentInfo;->applicationInfo:Landroid/content/pm/ApplicationInfo;

    new-instance v6, Landroidx/preference/Preference;
    invoke-direct {v6, v0}, Landroidx/preference/Preference;-><init>(Landroid/content/Context;)V

    const-string v7, "f25_custom"
    invoke-virtual {v6, v7}, Landroidx/preference/Preference;->setKey(Ljava/lang/String;)V

    invoke-virtual {v4, v1}, Landroid/content/pm/PackageItemInfo;->loadLabel(Landroid/content/pm/PackageManager;)Ljava/lang/CharSequence;
    move-result-object v7
    invoke-virtual {v6, v7}, Landroidx/preference/Preference;->setTitle(Ljava/lang/CharSequence;)V

    iget-object v7, v4, Landroid/content/pm/PackageItemInfo;->metaData:Landroid/os/Bundle;
    const-string v8, "com.android.settings.summary"
    invoke-virtual {v7, v8}, Landroid/os/BaseBundle;->getInt(Ljava/lang/String;)I
    move-result v7
    invoke-virtual {v1, v3, v7, v5}, Landroid/content/pm/PackageManager;->getText(Ljava/lang/String;ILandroid/content/pm/ApplicationInfo;)Ljava/lang/CharSequence;
    move-result-object v7
    invoke-virtual {v6, v7}, Landroidx/preference/Preference;->setSummary(Ljava/lang/CharSequence;)V

    new-instance v7, Landroid/content/Intent;
    invoke-direct {v7}, Landroid/content/Intent;-><init>()V
    invoke-virtual {v7, v2}, Landroid/content/Intent;->setComponent(Landroid/content/ComponentName;)Landroid/content/Intent;
    invoke-virtual {v6, v7}, Landroidx/preference/Preference;->setIntent(Landroid/content/Intent;)V

    iget v7, v4, Landroid/content/pm/PackageItemInfo;->icon:I
    invoke-virtual {v1, v3, v7, v5}, Landroid/content/pm/PackageManager;->getDrawable(Ljava/lang/String;ILandroid/content/pm/ApplicationInfo;)Landroid/graphics/drawable/Drawable;
    move-result-object v7
    invoke-virtual {v7}, Landroid/graphics/drawable/Drawable;->mutate()Landroid/graphics/drawable/Drawable;
    move-result-object v7
    invoke-virtual {v0}, Landroid/content/Context;->getTheme()Landroid/content/res/Resources$Theme;
    move-result-object v8
    invoke-virtual {v7, v8}, Landroid/graphics/drawable/Drawable;->applyTheme(Landroid/content/res/Resources$Theme;)V
    invoke-virtual {v6, v7}, Landroidx/preference/Preference;->setIcon(Landroid/graphics/drawable/Drawable;)V

    invoke-virtual {p0, v6}, Landroidx/preference/PreferenceGroup;->addPreference(Landroidx/preference/Preference;)Z
    :try_end
    .catchall {:try_start .. :try_end} :failed

    return-void

    :failed
    move-exception v0
    return-void
.end method
