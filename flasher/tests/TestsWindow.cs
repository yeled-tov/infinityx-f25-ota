// The window itself, pressed as a person presses it, with a picture of every page. It is shown outside the screen.
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;

namespace F25Flasher
{
    static partial class Tests
    {
        static MainWindow w; static int shot;

        static void Pump(int ms) { DispatcherFrame f = new DispatcherFrame(); DispatcherTimer t = new DispatcherTimer(TimeSpan.FromMilliseconds(ms), DispatcherPriority.Background, delegate { f.Continue = false; }, Dispatcher.CurrentDispatcher); t.Start(); Dispatcher.PushFrame(f); t.Stop(); }
        static bool Until(Func<bool> f, int seconds) { DateTime t = DateTime.UtcNow.AddSeconds(seconds); while (DateTime.UtcNow < t) { if (f()) return true; Pump(20); } return f(); }

        static IEnumerable<DependencyObject> All(DependencyObject o)
        {
            yield return o;
            for (int i = 0; i < VisualTreeHelper.GetChildrenCount(o); i++) foreach (DependencyObject x in All(VisualTreeHelper.GetChild(o, i))) yield return x;
        }
        static Control Find(string id) { foreach (DependencyObject o in All(w)) { Control c = o as Control; if (c != null && c.IsVisible && AutomationProperties.GetAutomationId(c) == id) return c; } return null; }
        static string Words()
        {
            List<string> r = new List<string>();
            foreach (DependencyObject o in All(w)) { TextBlock t = o as TextBlock; if (t != null && t.IsVisible) r.Add(t.Inlines.Count > 0 ? string.Concat(t.Inlines.OfType<Run>().Select(x => x.Text)) : t.Text); }
            return string.Join("\n", r).Replace("\u200E", "").Replace("\u200F", "");
        }
        static bool Says(string s, int seconds = 15) { bool ok = Until(delegate { return Words().Replace("\u200F", "").Contains(s); }, seconds); Yes("the window says: " + s, ok, ok ? "" : Words().Replace("\n", " | ")); return ok; }
        static void Press(string id)
        {
            Control c = null; bool ok = Until(delegate { c = Find(id); return c != null && c.IsEnabled; }, 15);
            if (!ok) { Yes("there is a button " + id, false, Words().Replace("\n", " | ")); return; }
            ButtonBase b = (ButtonBase)c; ToggleButton t = b as ToggleButton;
            if (t != null) t.IsChecked = true; else b.RaiseEvent(new RoutedEventArgs(ButtonBase.ClickEvent));
            Pump(40);
        }
        static void Shot(string name)
        {
            Pump(300); w.UpdateLayout();
            FrameworkElement c = (FrameworkElement)w.Content; double k = 1.25;
            RenderTargetBitmap b = new RenderTargetBitmap((int)(c.ActualWidth * k), (int)(c.ActualHeight * k), 96 * k, 96 * k, PixelFormats.Pbgra32);
            DrawingVisual v = new DrawingVisual(); using (DrawingContext d = v.RenderOpen()) { Rect r = new Rect(0, 0, c.ActualWidth, c.ActualHeight); d.DrawRectangle(Ui.B("Page"), null, r); d.PushTransform(new ScaleTransform(-1, 1, c.ActualWidth / 2, 0)); d.DrawRectangle(new VisualBrush(c), null, r); }
            b.Render(v);
            PngBitmapEncoder e = new PngBitmapEncoder(); e.Frames.Add(BitmapFrame.Create(b));
            using (FileStream f = File.Create(Path.Combine(shots, (++shot).ToString("00") + "-" + name + ".png"))) e.Save(f);
            // nothing may be cut off: the page fits without scrolling
            foreach (DependencyObject o in All(w)) { ScrollViewer s = o as ScrollViewer; if (s != null && s.ScrollableHeight > 0.5) Yes("the page " + name + " fits", false, s.ScrollableHeight); }
        }
        static void Set(string k, string v) { string f = Path.Combine(fake, "phone.txt"); List<string> l = File.ReadAllLines(f).Where(x => !x.StartsWith(k + "=")).ToList(); l.Add(k + "=" + v); File.WriteAllLines(f, l); }

        static void Untick(string id) { Control c = null; Until(delegate { c = Find(id); return c != null && c.IsEnabled; }, 15); if (c == null) Yes("there is a tick " + id, false, Words()); else ((ToggleButton)c).IsChecked = false; Pump(40); }
        static void Open()
        {
            Directory.CreateDirectory(shots); Ui.Still = true;
            foreach (string d in new string[] { "versions", "download" }) App.Remove(Path.Combine(App.Folder, d));
            Application app = new Application { ShutdownMode = ShutdownMode.OnExplicitShutdown };
            app.DispatcherUnhandledException += delegate(object s, DispatcherUnhandledExceptionEventArgs e) { Yes("no crash", false, e.Exception); e.Handled = true; };
            Phone("mode=none");
            w = new MainWindow { WindowStartupLocation = WindowStartupLocation.Manual, Left = -20000, Top = -20000, ShowInTaskbar = false, ShowActivated = false };
            w.PreviewKeyDown += delegate(object s, System.Windows.Input.KeyEventArgs e) { e.Handled = true; };        // somebody works on this computer meanwhile
            w.Show(); w.Begin();
        }

        // what was on the phone is kept and goes back: every page of it
        static void KeepWindow()
        {
            shot = 60; App.Sources = new string[] { web + "23/" }; Open(); string agree = "agree-";
            Action go = delegate { for (int i = 1; i <= 3; i++) Press(agree + i); Press("go"); };
            Press("download"); Says("מחברים את הטלפון", 40);
            Fill("press=300", "piece=30", "comes=no"); string was = Holds("x"); Press("look-again"); Says("הטלפון נמצא"); Press("next");
            Says("מה לשמור מהטלפון?"); Says("אנשי קשר  ·  3", 30); Says("הודעות SMS  ·  50"); Says("תמונות וסרטונים  ·  4 קבצים"); Shot("keep");
            Back.Fixed = 1000; Untick("keep-google"); Says("אין מספיק מקום במחשב"); Yes("then it does not go on", !Find("next").IsEnabled, ""); Shot("keep-no-room"); Back.Fixed = -1; Press("keep-google"); Untick("keep-calls");
            Press("next"); Says("הצריבה מוחקת את מה שלא נשמר"); Says("אנשי קשר, אנשי קשר מחשבון גוגל, הודעות SMS, תמונות וסרטונים"); Shot("keep-agree"); go();
            Says("שומר במחשב את מה שסומן"); Shot("keeping"); Says("ההפעלה הראשונה לוקחת כמה דקות", 60); Shot("keep-waiting"); Yes("it can wait for another time", Find("later") != null, "");
            Set("back", "ready"); Set("mode", "device"); Says("חזרו לטלפון:", 60); Says("הטלפון מוכן"); Says("הטלפון כבר עלה"); Shot("keep-done"); Is("all the files are back", Holds("x"), was); Is("the calls were not ticked", Rows("calls"), ""); Is("nothing stays here", Kept, 0);

            // the cable: the things are on this computer, and the first page says so
            Phone("mode=none"); Press("another"); Says("מחברים את הטלפון"); Fill("cut=5", "press=300"); Says("הטלפון נמצא"); Press("next"); Says("מה לשמור מהטלפון?"); Says("אנשי קשר  ·  3", 30); Press("next"); go();
            Says("החיבור לטלפון נקטע", 60); Says("מה שנשמר ממנו נמצא במחשב"); Shot("keep-cut"); Press("home"); Says("ועוד לא חזרו אליו"); Shot("keep-left");
            Press("give-drop"); Says("אי אפשר להחזיר אותם"); Shot("keep-drop"); Press("stay"); Is("they are not deleted by one press", Kept, 1);
            // another phone does not get them by itself
            List<string> phone = File.ReadAllLines(Path.Combine(fake, "phone.txt")).ToList(); Phone("mode=device", "serial=OTHER0000001", "props=" + OurPhone); Press("give-back"); Says("זה טלפון אחר"); Shot("keep-other"); Press("other-no"); Is("and nothing went to it", string.Join("\n", Calls), "");
            Phone("mode=fastboot", "serial=OTHER0000001", "locked=no"); Press("use-here"); Says("הטלפון נמצא", 30); Press("next"); Says("הצריבה מוחקת את כל מה שיש בטלפון"); Yes("nor is it asked about them", Find("give-too") == null, ""); Press("back");
            // this one does
            Phone(phone.Select(x => x.StartsWith("mode=") ? "mode=fastbootd" : x).Concat(new string[] { "comes=no" }).ToArray()); Press("look-again"); Says("באמצע צריבה קודמת", 30); Press("next"); Says("להחזיר לטלפון הזה את מה שנשמר ממנו"); Shot("keep-again"); go();
            Says("ההפעלה הראשונה לוקחת כמה דקות", 60); Press("later"); Says("הטלפון נצרב, ומה שנשמר עוד לא חזר", 30); Shot("keep-later"); Is("they are still here", Kept, 1);
            Set("back", "ready"); Set("mode", "device"); Press("give-now"); Says("חזרו לטלפון:", 60); Is("all of it is back", Holds("x"), was); Is("and not here", Kept, 0);

            // from the first page, to a phone that is in use already; and deleted
            Phone("mode=none"); Press("another"); Says("מחברים את הטלפון"); Fill("comes=no", "press=300"); Says("הטלפון נמצא"); Press("next"); Says("אנשי קשר  ·  3", 30); Press("next"); go(); Says("ההפעלה הראשונה לוקחת כמה דקות", 60); Press("later"); Says("עוד לא חזר", 30);
            Set("mode", "device"); Press("give-up"); Says("ועוד לא חזרו אליו", 30); Is("the phone goes on", Phones("back"), "over");
            Set("mode", "unauthorized"); Press("give-back"); Says("מאשרים את המחשב על מסך הטלפון"); Set("mode", "device"); Says("הכול חזר לטלפון", 60); Shot("keep-returned"); Is("back once more", Holds("x"), was); Press("home"); Yes("the first page is empty of it", !Words().Contains("ועוד לא חזרו"), "");
            // a phone whose things cannot be seen
            Phone("mode=none"); Press("use-here"); Fill(); File.WriteAllText(Path.Combine(fake, "blind.txt"), ""); Says("הטלפון נמצא"); Press("next"); Says("אי אפשר לראות מה יש בטלפון", 30); Shot("keep-blind"); Press("keep-nothing"); Says("הצריבה מוחקת את כל מה שיש בטלפון"); File.Delete(Path.Combine(fake, "blind.txt"));
            w.Close(); Yes("it closes", !w.IsVisible, "");
        }

        static void Window()
        {
            App.Sources = new string[] { web + "none/", web + "slow/" }; Open();
            Says("צריך להוריד פעם אחת"); Shot("version");
            // the apps for a blocked phone: from the phone of the seller, from a file, for one edition, and away again
            Press("apps"); Says("עוד אין כאן אפליקציות"); Shot("apps-none"); Press("from-phone"); Says("מאיזה טלפון להעתיק"); Shot("apps-connect");
            Phone("mode=unauthorized"); Says("מסתכלים על הטלפון"); Phone("mode=device", "apps="); Says("לא נמצאו אפליקציות"); Press("apps");
            Phone("mode=device", "apps=org.example.luach=luach.apk+luach-arm64.apk;org.example.notes=notes.apk;org.example.siddur=siddur.apk;com.google.android.keep=no-name.apk"); Press("from-phone"); Says("אילו אפליקציות להוסיף"); Says("לוח שנה  ·  9.1");
            Yes("an app of Google is not offered", Find("app-com.google.android.keep") == null, ""); Yes("nothing is added before something is chosen", !Find("add").IsEnabled, "");
            Press("app-org.example.luach"); Press("app-org.example.notes"); Shot("apps-choose"); Press("add"); Says("מותקנות לבד בכל טלפון שנצרב כאן"); Until(delegate { return Find("remove-org.example.luach") != null; }, 10);
            Is("they are on this computer", string.Join(" ", Pack.All().Select(x => x.Package + ":" + x.Files.Length).OrderBy(x => x)), "org.example.luach:2 org.example.notes:1");
            Phone("mode=device", "nopull=1", "apps=org.example.siddur=siddur.apk"); Press("from-phone"); Press("app-org.example.siddur"); Press("add"); Says("לא הועתקה"); Shot("apps-not-copied"); Press("apps");
            w.FromFile(new string[] { Sample("siddur.apk") }); Until(delegate { return Find("remove-org.example.siddur") != null; }, 10); w.FromFile(new string[] { Sample("zip.apk") }); Says("זה לא קובץ של אפליקציה"); Press("apps");
            Press("camera-org.example.notes"); Is("one of them only for the edition with a camera", Pack.All().Find(x => x.Package == "org.example.notes").Editions, "3"); w.FromFile(new string[] { Sample("player.apk_") }); Until(delegate { return Find("remove-org.example.player") != null; }, 10); Shot("apps"); Press("remove-org.example.player"); Until(delegate { return Find("remove-org.example.player") == null; }, 5);
            Press("remove-org.example.luach"); Until(delegate { return Find("remove-org.example.luach") == null; }, 5); Is("one goes away", Pack.All().Count, 2);
            Phone("mode=none"); Press("back"); Says("אפליקציות לטלפון (2)"); Says("צריך להוריד פעם אחת");
            Press("download"); Says("מוריד את עדכון 23"); Until(delegate { return Words().Contains("MB לשנייה"); }, 5); Shot("downloading");
            Says("מחברים את הטלפון", 30); Says("מחכה לטלפון"); Shot("connect");
            Press("tab-old"); Shot("connect-old"); Press("tab-new");
            string usb = Path.Combine(fake, "usb.txt");
            File.WriteAllText(usb, "NoDebugging"); Says("עוד לא דולק"); Shot("no-debugging");
            File.WriteAllText(usb, "NoDriver"); Says("חסר מנהל ההתקן"); Shot("no-driver"); File.Delete(usb);
            Phone("mode=unauthorized"); Says("מסתכלים על הטלפון"); Shot("ask");
            Phone("mode=device", "battery=22", "account=1", "props=" + NewPhone.Replace("oem_unlock_allowed=1", "oem_unlock_allowed=0")); Says("עוד לא אפשר להמשיך"); Says("הסוללה חלשה"); Says("יש בטלפון חשבון גוגל"); Shot("not-yet");
            Yes("then nothing leads on", Find("next") == null, "");
            Phone("mode=device", "battery=83", "press=2500", "piece=60", "props=" + NewPhone); Press("look-again");
            Says("הטלפון נמצא"); Says("הקובץ של המערכת שלם"); Shot("found");
            Press("next"); Says("הצריבה מוחקת את כל מה שיש בטלפון"); Shot("agree");
            Yes("no flashing before all three", !Find("go").IsEnabled, ""); Press("agree-1"); Press("agree-2"); Yes("nor after two", !Find("go").IsEnabled, ""); Press("agree-3"); Shot("agreed");
            Press("go"); Says("לוחצים פעם אחת על כפתור הגברת העוצמה"); Shot("press");
            w.Close(); Pump(50); Yes("it does not close in the middle", w.IsVisible, ""); Says("הצריבה עוד לא הסתיימה"); Shot("close"); Press("stay");
            Says("נשאר", 30); Shot("flashing");
            Says("נצרב בהצלחה", 60); Says("בגרסה כשרה יופיעו לבד גם: Notes, סידור"); Shot("done"); foreach (PackApp x in Pack.All()) App.Remove(x.Dir); Is("one phone is counted", Store.Settings["flashed"], "1");

            // a phone of ours, only updated
            Phone("mode=device", "locked=no", "props=" + OurPhone); Press("another"); Says("כבר עם המערכת שלנו, עדכון 22"); Says("מה עושים בטלפון הזה?"); Press("how-keep"); Shot("ours");
            Press("next"); Says("שום דבר לא נמחק"); Shot("agree-update"); Press("go"); Says("נצרב בהצלחה", 60); Shot("updated");
            Yes("nothing was erased", !string.Join("\n", Calls).Contains("erase"), string.Join(",", Calls));

            // the cable, and once more
            Phone("mode=fastboot", "locked=no", "cut=5"); Press("another"); Press("next"); Press("agree-1"); Press("agree-2"); Press("agree-3"); Press("go");
            Says("החיבור לטלפון נקטע", 40); Says("הטלפון לא התקלקל"); Shot("cut");
            Set("mode", "fastbootd"); Press("again"); Says("באמצע צריבה קודמת"); Press("next"); Press("agree-1"); Press("agree-2"); Press("agree-3"); Press("go"); Says("נצרב בהצלחה", 60);
            Phone("mode=device", "props=" + NewPhone, "product=k68v1_64"); Press("another"); Press("next"); Press("agree-1"); Press("agree-2"); Press("agree-3"); Press("go"); Says("הטלפון הזה הוא לא F25", 40); Shot("other-phone");

            // the version: an older one here, and no internet
            Press("home"); Says("נמצא במחשב ומוכן לצריבה. זו הגרסה האחרונה."); Shot("latest");
            App.Remove(Path.Combine(App.Folder, "versions")); App.Sources = new string[] { web + "22/" }; w.Begin(); Press("download"); Says("מחברים את הטלפון", 30);
            App.Sources = new string[] { web + "23/" }; Press("back"); Says("יש עדכון חדש"); Says("יימחק מהמחשב"); Says("יש גרסה חדשה של תוכנת הצריבה"); Shot("update");
            Press("use-here"); Says("מחברים את הטלפון"); Is("the older one is still here", Store.Here().Update, 22);
            Press("back"); Press("download"); Says("מחברים את הטלפון", 30); Is("the newer one took its place", Store.Here().Update, 23);
            App.Sources = new string[] { "http://127.0.0.1:9/" }; Press("back"); Says("אין כרגע חיבור לאינטרנט"); Shot("offline");
            Press("use-here"); Says("מחברים את הטלפון");
            App.Remove(Path.Combine(App.Folder, "versions")); Press("back"); Says("אין חיבור לאינטרנט"); Shot("nothing");
            w.OwnFile(Path.Combine(work, "www", "23", "f25-23.img.xz")); Says("מחברים את הטלפון", 30);
            // the driver, once
            File.WriteAllText(Path.Combine(fake, "no-driver"), ""); App.Sources = new string[] { web + "22/" }; Press("back"); Press("download"); Says("פעם אחת במחשב הזה", 30); Shot("driver"); Press("driver"); Says("מחברים את הטלפון", 30);
            // the F21: chosen on the first page, and once more when the wrong phone is connected
            App.Sources = new string[] { web + "23/" }; Phone("mode=none"); Press("back"); Press("phone-f21"); Says("צריבת Qin F21 Pro"); Says("צריך להוריד פעם אחת"); Shot("f21-version");
            Press("download"); Says("מחברים את הטלפון", 30); Phone("mode=device", "props=" + NewPhone); Says("הטלפון הזה הוא F25"); Shot("other-kind"); Press("switch"); Says("יש עדכון חדש"); Is("the program goes over to it", Kind.Now.Id, "F25");
            Phone("mode=none"); Press("phone-f21"); Says("זו הגרסה האחרונה"); Press("use-here"); Says("מחברים את הטלפון");
            // one that does not start: it is caught in its first seconds, and only when the person chose that
            string starts = Path.Combine(fake, "starts.txt"); File.WriteAllText(starts, ""); Pump(600); Yes("a new phone is not sent to fastboot by itself", File.Exists(starts), "");
            File.Delete(starts); Press("tab-old"); Says("ומכבים אותו"); Shot("f21-off"); File.WriteAllText(starts, "");
            Says("הטלפון ענה"); Yes("it was asked", !File.Exists(starts), ""); Shot("f21-starting");
            Phone("mode=fastboot", "locked=no", "piece=20", "product=k61v1_64_bsp", F21Super, F21Keys, F21Parts); Says("במצב צריבה"); Press("look-again"); Phone("mode=none"); Says("מחברים את הטלפון");
            Press("tab-new");
            // the newer phone of that name, with the red strip
            Phone("mode=device", "piece=20", "props=" + RedF21); Says("ה־F21 עם השקע האדום נעול"); Says("כפתור שאין בדגם הזה"); Shot("f21-newer"); Yes("it cannot go on", !Words().Contains("המשך") , Words());
            Phone("mode=none"); Press("look-again"); Says("מחברים את הטלפון");
            Phone("mode=device", "piece=20", "props=" + RedF21.Replace("flash.locked=1", "flash.locked=0")); Says("הדגם עם השקע האדום"); Says("יש בו פחות מקום"); Shot("f21-newer-open"); Yes("an open one can go on", Find("next") != null, Words());
            Phone("mode=none"); Press("look-again"); Says("מחברים את הטלפון");
            // unplugged at the very moment it is looked at: the program goes on looking
            Phone("mode=fastboot", "vanish=yes"); Yes("it was unplugged", Until(delegate { try { return File.ReadAllText(Path.Combine(fake, "phone.txt")).Contains("mode=none"); } catch (IOException) { return false; } }, 10), "");
            Phone("mode=device", "piece=20", "props=" + OldF21, "product=k61v1_64_bsp", F21Super, F21Keys, F21Parts); Says("הטלפון הוא F21"); Shot("f21-found");
            Press("next"); Press("agree-1"); Press("agree-2"); Press("agree-3"); Press("go"); Says("נצרב בהצלחה", 60); Shot("f21-done"); Is("it is remembered", Store.Settings["phone"], "F21");
            Yes("no code is written anywhere", !Words().Contains("*#"), "");
            w.Close(); Yes("it closes", !w.IsVisible, "");
        }
    }
}
