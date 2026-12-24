.class public final Lorg/f25/heb/K;
.super Ljava/lang/Object;
.source "K.smali"

# Injected into the launcher and the dialer: these phones have a keypad, so a digit, a star or a pound key begins to dial, on
# the home screen and on every page of the dialer. (On the home screen Android would have searched for the digit, and the
# dialer did nothing with it while its own keypad was not open.) Digits that come before the keypad is open are collected, so a
# number that is typed fast stays whole. Java equivalent:
#
#   private static String text = "";  private static long at;
#   public static boolean down(Activity a, int code, KeyEvent e) {
#       char c;
#       if (code >= KEYCODE_0 && code <= KEYCODE_9) c = (char) (code - KEYCODE_0 + '0');
#       else if (code == KEYCODE_STAR) c = '*';
#       else if (code == KEYCODE_POUND) c = '#';
#       else return false;
#       if (e.getRepeatCount() != 0 || !e.hasNoModifiers()) return false;
#       try {
#           int id = a.getResources().getIdentifier("digits", "id", a.getPackageName());
#           View v = id == 0 ? null : a.findViewById(id);
#           if (v != null && v.isShown()) { v.requestFocus(); return v.onKeyDown(code, e); }     // the keypad is open: type into it
#           long now = e.getEventTime();
#           text = (now - at < 1500 ? text : "").concat(String.valueOf(c));
#           at = now;
#           a.startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", text, null)).addFlags(FLAG_ACTIVITY_NEW_TASK));
#           return true;
#       } catch (Throwable t) { return false; }                                  // no dialer in this phone: as it was
#   }

.field private static at:J

.field private static text:Ljava/lang/String;

.method public static down(Landroid/app/Activity;ILandroid/view/KeyEvent;)Z
    .locals 8

    const/4 v7, 0x0

    const/4 v0, 0x7

    if-lt p1, v0, :no

    const/16 v0, 0x10

    if-gt p1, v0, :star

    add-int/lit8 v0, p1, 0x29

    goto :key

    :star
    const/16 v0, 0x11

    if-ne p1, v0, :pound

    const/16 v0, 0x2a

    goto :key

    :pound
    const/16 v0, 0x12

    if-ne p1, v0, :no

    const/16 v0, 0x23

    :key
    int-to-char v0, v0

    invoke-virtual {p2}, Landroid/view/KeyEvent;->getRepeatCount()I

    move-result v1

    if-nez v1, :no

    invoke-virtual {p2}, Landroid/view/KeyEvent;->hasNoModifiers()Z

    move-result v1

    if-eqz v1, :no

    :try_start
    invoke-virtual {p0}, Landroid/app/Activity;->getResources()Landroid/content/res/Resources;

    move-result-object v1

    const-string v2, "digits"

    const-string v3, "id"

    invoke-virtual {p0}, Landroid/app/Activity;->getPackageName()Ljava/lang/String;

    move-result-object v4

    invoke-virtual {v1, v2, v3, v4}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I

    move-result v1

    if-eqz v1, :open

    invoke-virtual {p0, v1}, Landroid/app/Activity;->findViewById(I)Landroid/view/View;

    move-result-object v1

    if-eqz v1, :open

    invoke-virtual {v1}, Landroid/view/View;->isShown()Z

    move-result v2

    if-eqz v2, :open

    invoke-virtual {v1}, Landroid/view/View;->requestFocus()Z

    invoke-virtual {v1, p1, p2}, Landroid/view/View;->onKeyDown(ILandroid/view/KeyEvent;)Z

    move-result v0

    return v0

    :open
    invoke-virtual {p2}, Landroid/view/KeyEvent;->getEventTime()J

    move-result-wide v1

    sget-wide v3, Lorg/f25/heb/K;->at:J

    sub-long v3, v1, v3

    const-wide/16 v5, 0x5dc

    cmp-long v3, v3, v5

    if-gez v3, :first

    sget-object v3, Lorg/f25/heb/K;->text:Ljava/lang/String;

    if-nez v3, :more

    :first
    const-string v3, ""

    :more
    invoke-static {v0}, Ljava/lang/String;->valueOf(C)Ljava/lang/String;

    move-result-object v0

    invoke-virtual {v3, v0}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lorg/f25/heb/K;->text:Ljava/lang/String;

    sput-wide v1, Lorg/f25/heb/K;->at:J

    const-string v1, "tel"

    const/4 v2, 0x0

    invoke-static {v1, v0, v2}, Landroid/net/Uri;->fromParts(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Landroid/net/Uri;

    move-result-object v0

    new-instance v1, Landroid/content/Intent;

    const-string v2, "android.intent.action.DIAL"

    invoke-direct {v1, v2, v0}, Landroid/content/Intent;-><init>(Ljava/lang/String;Landroid/net/Uri;)V

    const/high16 v0, 0x10000000

    invoke-virtual {v1, v0}, Landroid/content/Intent;->addFlags(I)Landroid/content/Intent;

    invoke-virtual {p0, v1}, Landroid/app/Activity;->startActivity(Landroid/content/Intent;)V
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :no

    const/4 v7, 0x1

    :no
    return v7
.end method
