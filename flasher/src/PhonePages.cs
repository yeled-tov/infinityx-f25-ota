// The pages of one phone: connecting it, what was found, the consent, the flashing and the end.
using System;
using System.Collections.Generic;
using System.Threading;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Shell;

namespace F25Flasher
{
    public sealed partial class MainWindow
    {
        // ---------- 2: connecting ----------
        bool flashedBefore;                                   // the page of a phone that already has our system

        static UIElement Do(int n, string text) { return Ui.Beside(Ui.Number(n, 32, "Blue", "BlueSoft"), Ui.Text(text, 16), 14); }

        void Connect()
        {
            phone = null; erase = true; keep = null;
            StackPanel tabs = new StackPanel { Orientation = Orientation.Horizontal };
            RadioButton fresh = new RadioButton { Content = "טלפון חדש מהקופסה", Style = (Style)Ui.Look["Tab"], IsChecked = !flashedBefore }, old = new RadioButton { Content = "טלפון שכבר נצרב, או שלא נדלק", Style = (Style)Ui.Look["Tab"], IsChecked = flashedBefore };
            AutomationProperties.SetAutomationId(fresh, "tab-new"); AutomationProperties.SetAutomationId(old, "tab-old");
            tabs.Children.Add(fresh); tabs.Children.Add(old);
            Border both = new Border { Background = (Brush)new BrushConverter().ConvertFrom("#E3E9F5"), CornerRadius = new CornerRadius(12), Padding = new Thickness(4), Child = tabs, HorizontalAlignment = HorizontalAlignment.Left };
            string lrOem = Ui.En("OEM unlocking"), lrUsb = Ui.En("USB debugging");
            StackPanel one = Ui.Stack(13,
                Do(1, "**מדליקים את הטלפון** ומדלגים על ההגדרה הראשונית. אין צורך ב־SIM או בחשבון גוגל."),
                Do(2, "**הגדרות ← מידע על הטלפון**, ולוחצים שבע פעמים ברצף על **מספר Build**."),
                Do(3, "**הגדרות ← מערכת ← אפשרויות למפתחים**, ומדליקים שני כפתורים:\n**ביטול נעילה של OEM** \u200F(" + lrOem + ")\u200F וגם **ניפוי באגים ב־USB** \u200F(" + lrUsb + ")\u200F."),
                Do(4, "**מחברים את הטלפון למחשב** בכבל USB. על המסך שלו מופיעה שאלה: מסמנים „תמיד” ולוחצים **אישור**."),
                Ui.Text("הכפתור של OEM אפור? מחברים את הטלפון לרגע ל־Wi‑Fi. יש בטלפון חשבון גוגל? מסירים אותו קודם (הגדרות ← חשבונות).", 14, "Soft"));
            StackPanel two = Ui.Stack(13,
                Do(1, "**מכבים את הטלפון** ומנתקים אותו מהכבל."),
                Do(2, "מחזיקים יחד את **הגברת העוצמה** ואת **כפתור ההפעלה**, עד שמופיע תפריט קטן."),
                Do(3, "לוחצים על **הגברת העוצמה** עד שהחץ מגיע ל־" + Ui.En("Fastboot Mode") + ", ואז על **החלשת העוצמה** כדי לבחור."),
                Do(4, "**מחברים את הטלפון למחשב** בכבל USB."),
                Ui.Text("לא הופיע תפריט? מנסים שוב עם החלשת העוצמה וכפתור ההפעלה, עד שמופיעה המילה FASTBOOT.", 14, "Soft"));
            // the F21 has no key for "volume down", and needs none
            if (Kind.Now == Kind.F21) two = Ui.Stack(13,
                Do(1, "**מנתקים את הטלפון מהכבל ומכבים אותו.** הוא תקוע? מחזיקים את כפתור ההפעלה כ־15 שניות, או מוציאים את הסוללה ומחזירים."),
                Do(2, "**מחברים אותו כבוי למחשב** בכבל USB, ולא לוחצים על כלום. התוכנה תופסת אותו ברגע שהוא מתעורר ומכניסה אותו למצב צריבה."),
                Do(3, "על המסך שלו מופיעה המילה **FASTBOOT**, והתוכנה ממשיכה לבד."),
                Ui.Text("לא קרה כלום אחרי חצי דקה? מנתקים את הכבל, מכבים שוב ומחברים שוב. בפעם הראשונה במחשב Windows עוד מתקין את החיבור, ולפעמים צריך פעמיים.", 14, "Soft"));
            Border inside = Ui.Card(flashedBefore ? two : one, "Card", "Line", 22);
            fresh.Checked += delegate { flashedBefore = false; inside.Child = one; }; old.Checked += delegate { flashedBefore = true; inside.Child = two; };
            ContentControl state = new ContentControl { Focusable = false };
            AutomationProperties.SetAutomationId(state, "state");
            int mine = Show(PConnect, "מחברים את הטלפון", only ? "רק פתיחת הנעילה של היצרן (בוטלודר). המערכת שבטלפון נשארת כמו שהיא." : "", Ui.Stack(14, both, inside, state), Report(), Ui.Button("חזרה", "Second", Begin, "back"));
            Mode shown = Mode.Many; bool first = true;
            Action<Mode> say = delegate(Mode m) { if (!first && m == shown) return; first = false; shown = m; state.Content = State(m); };
            say(Mode.None);
            Thread t = new Thread(delegate()
            {
                while (mine == turn)
                {
                    Phone n;
                    try { n = Look.Now(); if (n.Mode == Mode.Android || n.Mode == Mode.Fastboot || n.Mode == Mode.Fastbootd) Look.Details(n); }
                    catch (Trouble e) { On(delegate { if (mine == turn) Wrong(e, Connect); }); return; }
                    catch (Exception e) { App.Log("looking for a phone: " + e); n = new Phone(); }
                    if (mine != turn) return;
                    if (n.Mode == Mode.Android || n.Mode == Mode.Fastboot || n.Mode == Mode.Fastbootd || n.Mode == Mode.Recovery) { On(delegate { if (mine == turn) { phone = n; Check(); } }); return; }
                    On(delegate { if (mine == turn) say(n.Mode); });
                    Thread.Sleep(Tools.Fixed != null ? 60 : 1200);
                }
            }) { IsBackground = true };
            t.Start();
            FirstSeconds.Listen(delegate { return mine == turn && flashedBefore; }, delegate { return mine == turn; });
        }

        UIElement State(Mode m)
        {
            string text, back = "WarnSoft"; FrameworkElement icon = Ui.Icon("\uE7BA", 22, "Warn"); Button b = null;
            switch (m)
            {
                case Mode.NoDebugging: text = "**הטלפון מחובר, אבל „ניפוי באגים ב־USB” עוד לא דולק** (שלב 3)."; break;
                case Mode.Unauthorized: text = "**מסתכלים על הטלפון:** יש שם שאלה אם לאשר את המחשב. מסמנים „תמיד” ולוחצים „אישור”."; Ui.Pulse(icon); break;
                case Mode.Starting: text = "**הטלפון ענה.** הוא נכנס עכשיו למצב צריבה."; back = "BlueSoft"; icon = Ui.Dots("Blue"); break;
                case Mode.Offline: text = "**הטלפון מתחבר…** אם זה נמשך, מנתקים את הכבל ומחברים שוב."; break;
                case Mode.Many: text = "**מחובר יותר מטלפון אחד.** משאירים רק את הטלפון שצורבים."; break;
                case Mode.NoDriver: text = "**הטלפון מחובר, אבל ל־Windows חסר מנהל ההתקן שלו.**"; b = Ui.Button("התקנה", "Link", delegate { PutDriver(Connect); }, "driver"); break;
                case Mode.Chip: text = "**עונה רק השבב של הטלפון,** ותוכנת ההפעלה שלו לא עולה."; b = Ui.Button("בדיקה ותיקון", "Link", Doctor, "doctor"); break;
                case Mode.NoPort: text = "**Windows מתקין את החיבור לטלפון.** אם זה נמשך, מנתקים את הכבל ומחברים שוב."; break;
                default: text = "**מחכה לטלפון…** ברגע שהוא יחובר התוכנה תמשיך בעצמה."; back = "BlueSoft"; icon = Ui.Dots("Blue"); b = Ui.Button("לא קורה כלום?", "Link", Doctor, "doctor"); break;
            }
            return Ui.Card(Ui.Beside(icon, Ui.Text(text, 16), 16, b), back, back, 16);
        }

        // ---------- 3: what was found ----------
        sealed class Found { public string Kind, Title, Text; public Found(string k, string h, string t) { Kind = k; Title = h; Text = t; } }

        static UIElement Row(Found f)
        {
            string icon = f.Kind == "ok" ? "\uE73E" : f.Kind == "bad" ? "\uE711" : f.Kind == "warn" ? "\uE7BA" : "\uE916", brush = f.Kind == "ok" ? "Good" : f.Kind == "bad" ? "Bad" : f.Kind == "warn" ? "Warn" : "Blue";
            return Ui.Beside(Ui.Circle(icon, 34, brush, brush + "Soft"), Ui.Text("**" + f.Title + "**" + (f.Text == "" ? "" : "  ·  " + f.Text), 16), 14);
        }

        static Found Other(Phone p) { return new Found("bad", "הטלפון הזה הוא " + p.Is.Id, "במסך הראשון נבחר " + Kind.Now.Id + ". לכל טלפון יש קובץ משלו."); }

        List<Found> Judge(Phone p)
        {
            List<Found> r = new List<Found>();
            if (p.Newer && p.Unlocked != true) { r.Add(new Found("bad", F25Flasher.Phone.NewerTitle, F25Flasher.Phone.NewerText + " שום דבר לא נכתב אליו.")); return r; }
            if (p.Newer) r.Add(new Found("warn", "הדגם עם השקע האדום", "יש בו פחות מקום. התוכנה תבדוק שהמערכת נכנסת לפני שהיא מוחקת משהו, והאפליקציות הנוספות לטלפון כשר לא יותקנו בו."));
            if (p.Mode == Mode.Android)
            {
                r.Add(p.Is == Kind.Now ? new Found("ok", "הטלפון הוא " + p.Is.Id, p.Ours ? "כבר עם המערכת שלנו, עדכון " + p.Update : "אנדרואיד " + p.Release) : p.Is != null ? Other(p)
                              : new Found("bad", "זה לא נראה כמו " + Kind.Now.Id, "הטלפון מזדהה בשם " + Ui.En(p.Model == "" ? "?" : p.Model) + ". התוכנה מתאימה רק ל־Qin F25 ול־Qin F21 Pro."));
                if (p.Battery >= 0) r.Add(p.Battery >= 50 ? new Found("ok", "הסוללה טעונה", p.Battery + "%") : p.Battery >= 30 ? new Found("warn", "הסוללה חצי ריקה", p.Battery + "%. עדיף לטעון לפני שממשיכים.") : new Found("bad", "הסוללה חלשה", p.Battery + "%. טוענים לפחות ל־50% ולוחצים „בדיקה חוזרת”."));
                if (p.Unlocked == true) r.Add(new Found("ok", "הטלפון פתוח לצריבה", ""));
                else if (p.UnlockAllowed == false) r.Add(new Found("bad", "„ביטול נעילה של OEM” כבוי", "מדליקים אותו בטלפון: הגדרות ← מערכת ← אפשרויות למפתחים, ולוחצים „בדיקה חוזרת”."));
                else r.Add(new Found("ok", "אפשר לפתוח אותו לצריבה", "באמצע תתבקשו ללחוץ על כפתור בטלפון."));
                if (p.Accounts > 0) r.Add(new Found("warn", "יש בטלפון חשבון גוגל", "מסירים אותו לפני הצריבה (הגדרות ← חשבונות), אחרת הטלפון עלול לבקש אחריה את הסיסמה שלו."));
            }
            else if (p.Mode == Mode.Recovery) r.Add(new Found("ok", "הטלפון מחובר", "במצב שחזור. הדגם נבדק בתחילת הצריבה, לפני שכותבים משהו."));
            else if (p.Mode == Mode.Fastbootd) r.Add(new Found("ok", "הטלפון מחובר", "באמצע צריבה קודמת. הדגם נבדק שוב לפני שכותבים משהו."));
            else
            {
                r.Add(p.Is == Kind.Now ? new Found("ok", "הטלפון הוא " + p.Is.Id, "במצב צריבה") : p.Is != null ? Other(p) : new Found("bad", "הטלפון הזה הוא לא " + Kind.Now.Id, "הוא מזדהה בשם " + Ui.En(p.Product == "" ? "?" : p.Product) + "."));
                if (p.BatteryGood != null) r.Add(p.BatteryGood == true ? new Found("ok", "הסוללה מספיקה", "") : new Found("bad", "הסוללה חלשה", "מכבים את הטלפון, טוענים אותו ומתחילים שוב."));
                r.Add(p.Unlocked == true ? new Found("ok", "הטלפון פתוח לצריבה", "") : new Found("ok", "הטלפון עוד נעול", "באמצע תתבקשו ללחוץ על כפתור בטלפון."));
            }
            return r;
        }

        void Check()
        {
            Phone p = phone; List<Found> all = Judge(p);
            if (only && p.Unlocked == true && p.Is == Kind.Now) { Opened(true); return; }
            bool bad = false; foreach (Found f in all) if (f.Kind == "bad") bad = true;
            StackPanel list = new StackPanel(); foreach (Found f in all) { FrameworkElement e = (FrameworkElement)Row(f); e.Margin = new Thickness(0, 0, 0, 12); list.Children.Add(e); }
            ContentControl file = new ContentControl { Focusable = false }; list.Children.Add(file);
            // only a phone with our system can keep what is on it
            UIElement choice = null; erase = true;
            if (!bad && !only && p.Unlocked == true && (p.Ours || p.Mode == Mode.Fastboot))
            {
                RadioButton full = new RadioButton { Style = (Style)Ui.Look["Choice"], GroupName = "how", IsChecked = true, Content = Ui.Text("**צריבה מלאה.** הכול נמחק, והטלפון עולה עם מסך לבחירת הגרסה.", 15) },
                            keep = new RadioButton { Style = (Style)Ui.Look["Choice"], GroupName = "how", Content = Ui.Text("**עדכון בלבד.** האפליקציות, התמונות והגרסה שנבחרה נשארים." + (p.Ours ? "" : " רק אם הטלפון כבר עם המערכת שלנו."), 15) };
                AutomationProperties.SetAutomationId(full, "how-full"); AutomationProperties.SetAutomationId(keep, "how-keep");
                full.Checked += delegate { erase = true; }; keep.Checked += delegate { erase = false; };
                choice = Ui.Stack(10, Ui.Text("מה עושים בטלפון הזה?", 17, "Ink", true), full, keep);
            }
            Button next = Ui.Button("המשך", "Button", delegate { if (!only && erase && p.Mode == Mode.Android && use.Back) Keep(); else { keep = null; Agree(); } }, "next"), look = Ui.Button("בדיקה חוזרת", bad ? "Button" : "Second", Connect, "look-again");
            next.IsEnabled = false;
            Kind other = p.Is != null && p.Is != Kind.Now && !(p.Newer && p.Unlocked != true) ? p.Is : null;
            Button[] row = other != null ? new Button[] { Ui.Button("מעבר ל־" + other.Id, "Button", delegate { Take(other); }, "switch"), Ui.Button("חזרה", "Second", Connect, "back") } : bad ? new Button[] { look, Ui.Button("חזרה", "Second", Connect, "back") } : new Button[] { next, look };
            int mine = Show(PCheck, bad ? "עוד לא אפשר להמשיך" : "הטלפון נמצא", bad ? "" : only ? "בודקים שאפשר לפתוח את הנעילה." : "בודקים שהכול מוכן לפני הצריבה.", Ui.Stack(18, Ui.Card(list, "Card", "Line", 22), choice), Report(), row);
            if (bad) return;
            if (only) { next.IsEnabled = true; next.IsDefault = true; next.Focus(); return; }
            file.Content = Row(new Found("busy", "בודק שהקובץ של המערכת שלם", use.Title));
            Work(delegate { Store.Check(use, delegate(string w, double part, string m) { if (mine != turn) return false; On(delegate { if (mine == turn && part < 1) ((TextBlock)((DockPanel)file.Content).Children[1]).Text = "בודק שהקובץ של המערכת שלם  ·  " + Math.Floor(part * 100) + "%"; }); return true; }); },
                delegate { file.Content = Row(new Found("ok", "הקובץ של המערכת שלם", use.Title)); next.IsEnabled = true; next.IsDefault = true; next.Focus(); },
                delegate(Trouble t) { Wrong(t, Begin); });
        }

        // ---------- what to keep from the phone while it is flashed ----------
        List<Part> keep; Backup waiting; bool giveBack;       // what is kept now; what was kept before and has not gone back yet

        const string NotKept = "**לא נשמרים:** האפליקציות עצמן, חשבונות, סיסמאות של Wi-Fi, ומה ששמור בתוך אפליקציות.";

        void Keep()
        {
            Phone p = phone; List<Part> found = null; TextBlock word = Ui.Text("מסתכל מה יש בטלפון…", 17);
            int mine = Show(PCheck, "מה לשמור מהטלפון?", "בודק כמה יש מכל דבר. עוד לא מעתיקים כלום.", Ui.Card(Ui.Beside(Ui.Dots("Blue"), word, 18), "Card", "Line", 26), Report(), Ui.Button("חזרה", "Second", Check, "back"));
            Work(delegate { found = Back.See(p.Serial, delegate(double part, string text) { On(delegate { if (mine == turn && text != "") word.Text = "מסתכל מה יש בטלפון  ·  " + text; }); return mine == turn; }); },
                delegate { Keep(found); },
                delegate(Trouble t)
                {
                    Show(PCheck, "אי אפשר לראות מה יש בטלפון", "", Ui.Card(Ui.Beside(Ui.Circle("\uE7BA", 54, "Warn", "WarnSoft"), Ui.Text(t.Help + "\nאפשר גם להמשיך בלי לשמור, אם אין בטלפון שום דבר חשוב.", 17), 18), "Card", "Line", 24), Report(),
                        Ui.Button("ניסיון נוסף", "Button", Keep, "again"), Ui.Button("להמשיך בלי לשמור", "Second", delegate { keep = null; Agree(); }, "keep-nothing"));
                });
        }

        void Keep(List<Part> found)
        {
            if (found.Count == 0) { keep = null; Agree(); return; }
            StackPanel list = new StackPanel(); TextBlock sum = Ui.Text(" ", 15, "Soft"); Button next = Ui.Button("המשך", "Button", delegate { keep = found.FindAll(delegate(Part x) { return x.On; }); Agree(); }, "next");
            Action count = delegate
            {
                long room = Back.Room, need = Back.Needs(found), bytes = 0; int n = 0; foreach (Part x in found) if (x.On) { n++; bytes += x.Bytes; }
                bool fits = need <= room; next.IsEnabled = fits;
                Ui.Fill(sum, n == 0 ? "**שום דבר לא נשמר.** הכול יימחק מהטלפון." : !fits ? "**אין מספיק מקום במחשב:** צריך " + App.Size(need) + ", ופנויים " + App.Size(room) + ". מורידים סימון, או מפנים מקום."
                    : "מסומנים " + App.Size(bytes) + ". השמירה וההחזרה מוסיפות " + App.Time(Back.Seconds(found, false) + Back.Seconds(found, true) + 300) + ".");
                sum.Foreground = Ui.B(fits && n > 0 ? "Soft" : "Bad");
            };
            foreach (Part x in found)
            {
                Part p = x; bool can = p.Count > 0;
                CheckBox box = new CheckBox { Style = (Style)Ui.Look["Tick"], IsChecked = p.On && can, IsEnabled = can, Margin = new Thickness(0, 0, 0, 5), Padding = new Thickness(16, 6, 16, 6), Content = Ui.Text("**" + p.Title + "**\u200F  ·  " + (!can ? "הטלפון לא מוסר אותם" : p.Id == "settings" ? p.Hint : p.Amount + (p.Hint == "" ? "" : "  ·  " + p.Hint)), 15) };
                AutomationProperties.SetAutomationId(box, "keep-" + p.Id);
                box.Checked += delegate { p.On = true; count(); }; box.Unchecked += delegate { p.On = false; count(); }; list.Children.Add(box);
            }
            count();
            Show(PCheck, "מה לשמור מהטלפון?", "מה שמסומן מועתק למחשב הזה, חוזר לטלפון אחרי הצריבה, ואז נמחק מהמחשב.", Ui.Stack(8, sum, list, Ui.Text(NotKept, 14, "Soft")), Report(), next, Ui.Button("חזרה", "Second", Check, "back"));
        }

        static string Day(Backup b) { return Ui.En(b.When.ToString("dd.MM.yyyy HH:mm")); }

        // from the first page: things that were kept, and whose phone did not get them back
        UIElement LeftHere()
        {
            List<Backup> left = Back.Left(); if (left.Count == 0) return null;
            StackPanel all = new StackPanel();
            foreach (Backup x in left)
            {
                Backup b = x; Button give = Ui.Button("להחזיר", "Link", delegate { GiveBack(b); }, "give-back"), drop = Ui.Button("למחוק מהמחשב", "Link", delegate { Forget(b); }, "give-drop");
                all.Children.Add(Ui.Card(Ui.Beside(Ui.Icon("\uE7BA", 20, "Warn"), Ui.Text("**נשמרו כאן דברים מטלפון " + b.Phone + ", ועוד לא חזרו אליו** (" + Day(b) + "): " + b.Names(true) + ".", 15), 14, Ui.Line(18, give, drop)), "WarnSoft", "WarnSoft", 14));
            }
            return all;
        }
        void Forget(Backup b)
        {
            Ask("למחוק מהמחשב את מה שנשמר?", b.Names(true) + ", מטלפון " + b.Phone + "\u200F (" + Day(b) + "). אחרי המחיקה אי אפשר להחזיר אותם.",
                Ui.Button("לא למחוק", "Button", delegate { cover.Visibility = Visibility.Collapsed; }, "stay"), Ui.Button("למחוק", "Second", delegate { Back.Forget(b); Begin(); }, "drop-yes"));
        }
        void GiveBack(Backup b) { GiveBack(b, false); }
        void GiveBack(Backup b, bool sure)
        {
            Store.Step p = Filling("מחזיר לטלפון את מה שנשמר", "מחברים את הטלפון בכבל, כשהוא דולק ו„ניפוי באגים ב־USB” פעיל בו. אם מופיעה בו שאלה, לוחצים „אישור”.", delegate { Calm(); Begin(); });
            Trouble bad = null; bool other = false;
            Work(delegate
            {
                Phone n;
                while ((n = Look.Now()).Mode != Mode.Android) { if (!p(n.Mode == Mode.Unauthorized ? "מאשרים את המחשב על מסך הטלפון" : n.Mode == Mode.Many ? "מחובר יותר מטלפון אחד" : "מחכה לטלפון…", 0, "")) throw new OperationCanceledException(); Thread.Sleep(Tools.Fixed != null ? 50 : 1500); }
                if (!sure && b.Owner != Back.Owner(n.Serial)) { other = true; return; }
                bad = Back.Put(n.Serial, b, delegate(double part, string text) { return p(text, part, ""); });
                if (bad == null) { Back.Done(n.Serial); Back.Forget(b); }
            }, delegate
            {
                Calm();
                if (other)
                {
                    Ask("זה טלפון אחר", "הדברים שנשמרו (" + b.Names(true) + ") הם מטלפון אחר, ולא מזה שמחובר עכשיו. להעביר אותם לטלפון הזה?",
                        Ui.Button("לא להעביר", "Button", Begin, "other-no"), Ui.Button("להעביר לטלפון הזה", "Second", delegate { GiveBack(b, true); }, "other-yes"));
                    return;
                }
                if (bad != null) { Wrong(bad, delegate { GiveBack(b); }); return; }
                Show(PDone, "הכול חזר לטלפון", "", Ui.Card(Ui.Beside(Ui.Circle("\uE73E", 54, "Good", "GoodSoft"), Ui.Text("**חזרו:** " + b.Names(false) + ".\nהם נמחקו מהמחשב הזה.", 17), 18), "Card", "Line", 24), Report(), Ui.Button("להתחלה", "Button", Begin, "home"));
            }, delegate(Trouble t) { Calm(); Wrong(t, delegate { GiveBack(b); }); });
        }

        // ---------- 4: the consent ----------
        void Agree()
        {
            Button go; Phone p = phone;
            if (only)
            {
                CheckBox[] both = new CheckBox[2]; string[] word = { "**הבנתי שהפתיחה מוחקת את כל מה שיש בטלפון** ואי אפשר לשחזר את זה.", "**הטלפון שלי, או שבעל הטלפון ביקש את זה.**" }; go = Ui.Button("פתיחת הנעילה", "Danger", Flash, "go"); go.IsEnabled = false; waiting = null; giveBack = false;
                RoutedEventHandler changed = delegate { go.IsEnabled = both[0].IsChecked == true && both[1].IsChecked == true; };
                for (int i = 0; i < 2; i++) { both[i] = new CheckBox { Style = (Style)Ui.Look["Tick"], Content = Ui.Text(word[i], 16) }; AutomationProperties.SetAutomationId(both[i], "agree-" + (i + 1)); both[i].Checked += changed; both[i].Unchecked += changed; }
                Show(PAgree, "הפתיחה מוחקת את כל מה שיש בטלפון", "כך קבע היצרן. תמונות, אנשי קשר, הודעות, אפליקציות וחשבונות נמחקים, והמערכת עצמה נשארת.", Ui.Stack(12, both[0], both[1],
                    Ui.Text("זה לוקח כשתי דקות, ובאמצע לוחצים פעם אחת על כפתור בטלפון. הפתיחה עלולה לבטל את האחריות של היצרן, ומאז הטלפון מציג בכל הפעלה הודעה קצרה באנגלית על כך שהוא פתוח.", 14, "Soft")), Report(), go, Ui.Button("חזרה", "Second", Check, "back"));
                return;
            }
            if (!erase)
            {
                go = Ui.Button("עדכון", "Button", Flash, "go");
                Show(PAgree, "מעדכנים את הטלפון ל" + use.Title, "", Ui.Card(Ui.Stack(14,
                    Row(new Found("ok", "שום דבר לא נמחק", "האפליקציות, התמונות והגרסה שנבחרה נשארים.")), Row(new Found("ok", "זה לוקח כמה דקות", "לא מנתקים את הכבל עד הסוף."))), "Card", "Line", 22), Report(), go, Ui.Button("חזרה", "Second", Check, "back"));
                return;
            }
            bool some = keep != null && keep.Count > 0; string names = ""; if (some) foreach (Part x in keep) names += (names == "" ? "" : ", ") + x.Title;
            // kept from this very phone, when its flashing was cut off
            waiting = some || !use.Back ? null : Back.Of(p.Serial); giveBack = waiting != null; CheckBox give = null;
            if (waiting != null)
            {
                give = new CheckBox { Style = (Style)Ui.Look["Tick"], IsChecked = true, Content = Ui.Text("**להחזיר לטלפון הזה את מה שנשמר ממנו** (" + Day(waiting) + "): " + waiting.Names(true) + ".", 16) };
                AutomationProperties.SetAutomationId(give, "give-too"); give.Checked += delegate { giveBack = true; }; give.Unchecked += delegate { giveBack = false; };
            }
            string[] say = { some ? "**הבנתי שמה שלא סימנתי נמחק מהטלפון** ואי אפשר לשחזר אותו." : "**הבנתי שהכול נמחק מהטלפון** ואי אפשר לשחזר את זה.", some ? "**האפליקציות, החשבונות וסיסמאות ה־Wi-Fi לא נשמרים,** ואני יודע שצריך להגדיר אותם מחדש." : "**שמרתי במקום אחר את מה שחשוב,** או שאין בטלפון שום דבר חשוב.", "**הטלפון שלי, או שבעל הטלפון ביקש את הצריבה.**" };
            CheckBox[] box = new CheckBox[3]; go = Ui.Button("מחיקה וצריבה", "Danger", Flash, "go"); go.IsEnabled = false;
            RoutedEventHandler turned = delegate { go.IsEnabled = box[0].IsChecked == true && box[1].IsChecked == true && box[2].IsChecked == true; };
            for (int i = 0; i < 3; i++) { box[i] = new CheckBox { Style = (Style)Ui.Look["Tick"], Content = Ui.Text(say[i], 16) }; AutomationProperties.SetAutomationId(box[i], "agree-" + (i + 1)); box[i].Checked += turned; box[i].Unchecked += turned; }
            string now = p.Release != "" && !p.Ours ? "מאנדרואיד " + p.Release + " לאנדרואיד 17" : "למערכת חדשה";
            string time = some ? App.Time(900 + Back.Seconds(keep, false) + Back.Seconds(keep, true)) : "בערך 10 דקות";
            Show(PAgree, some ? "הצריבה מוחקת את מה שלא נשמר" : "הצריבה מוחקת את כל מה שיש בטלפון", (some ? "נשמרים וחוזרים: " + names + ". " : "תמונות, אנשי קשר, הודעות, אפליקציות וחשבונות. ") + "הטלפון עובר " + now + " (" + use.Title + ").", Ui.Stack(12,
                give, box[0], box[1], box[2],
                Ui.Text("זה לוקח " + time + ", ובזמן הזה לא מנתקים את הכבל. פתיחת הנעילה של היצרן עלולה לבטל את האחריות שלו, ומאז הטלפון מציג בכל הפעלה הודעה קצרה באנגלית על כך שהוא פתוח.", 14, "Soft")), Report(), go, Ui.Button("חזרה", "Second", Check, "back"));
        }

        // ---------- 5: flashing ----------
        void Flash()
        {
            bool all = erase; int mine = 0; Func<bool> left = delegate { return mine != turn; }; Flasher f = only ? new Flasher(phone, left) : new Flasher(phone, use, all, left, keep, giveBack ? waiting : null); Ring ring = new Ring(196); TextBlock word = Ui.Text(" ", 15, "Soft"); word.TextAlignment = TextAlignment.Center; word.HorizontalAlignment = HorizontalAlignment.Center;
            StackPanel list = new StackPanel { VerticalAlignment = VerticalAlignment.Center }; ContentControl[] rows = new ContentControl[Flasher.Steps.Length]; int many = 0; for (int i = 0; i < rows.Length; i++) if (!f.Skipped(i)) many++;
            Action<int, int> mark = delegate(int i, int s)     // 0 later, 1 now, 2 done
            {
                FrameworkElement c = s == 1 ? (FrameworkElement)Wrap(Ui.Dots("Blue"), 44) : s == 2 ? Wrap(Ui.Circle("\uE73E", 26, "Good", "GoodSoft"), 44) : Wrap(new System.Windows.Shapes.Ellipse { Width = 10, Height = 10, Fill = Ui.B("Line") }, 44);
                rows[i].Content = Ui.Beside(c, Ui.Text(Flasher.Steps[i], 16, s == 0 ? "Soft" : "Ink", s == 1), 10);
            };
            for (int i = 0; i < rows.Length; i++) if (!f.Skipped(i)) { rows[i] = new ContentControl { Focusable = false, Margin = new Thickness(0, 0, 0, many > 8 ? 3 : 9) }; mark(i, 0); list.Children.Add(rows[i]); }
            Grid g = new Grid(); g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(250) }); g.ColumnDefinitions.Add(new ColumnDefinition());
            StackPanel middle = Ui.Stack(12, ring, word); middle.VerticalAlignment = VerticalAlignment.Center; g.Children.Add(middle); Grid.SetColumn(list, 1); list.Margin = new Thickness(26, 0, 0, 0); g.Children.Add(list);
            ContentControl note = new ContentControl { Focusable = false };
            Action<Need> need = delegate(Need n) { note.Content = Note(n); if (n != Need.Nothing) { System.Media.SystemSounds.Exclamation.Play(); if (WindowState == WindowState.Minimized) WindowState = WindowState.Normal; Activate(); } };
            mine = Show(PFlash, only ? "פותח את נעילת היצרן" : all ? "צורב את הטלפון" : "מעדכן את הטלפון", "", Ui.Stack(14, note, Ui.Card(g, "Card", "Line", many > 8 ? 18 : 24)), null);
            note.Content = Note(Need.Nothing);
            TaskbarItemInfo.ProgressState = TaskbarItemProgressState.Normal;
            double sum = 0; for (int i = 0; i < f.Weight.Length; i++) if (!f.Skipped(i)) sum += f.Weight[i];
            int at = -1; DateTime from = DateTime.UtcNow;
            f.Wants = delegate(Need n) { On(delegate { if (mine == turn) need(n); }); };
            f.Say = delegate(int i, double part, string text)
            {
                On(delegate
                {
                    if (mine != turn) return;
                    if (i != at) { for (int k = 0; k < rows.Length; k++) if (rows[k] != null && (k < i && k >= at || k == i)) mark(k, k < i ? 2 : 1); at = i; word.Text = " ";
                        // the system is in the phone: from here on nothing can harm it
                        if (i == Flasher.Wake) { writing = false; Button later = Ui.Button("להחזיר אחר כך", "Second", delegate { f.Later = true; }, "later"); buttons.Children.Clear(); buttons.Children.Add(later); }
                        else if (i == Flasher.Return) buttons.Children.Clear(); }
                    double done = 0; for (int k = 0; k < i; k++) if (!f.Skipped(k)) done += f.Weight[k];
                    ring.Value = Math.Max(ring.Value, (done + part * f.Weight[i]) / sum); if (text != "") word.Text = text;
                    TaskbarItemInfo.ProgressValue = ring.Value;
                });
            };
            writing = true; close.IsEnabled = true;
            Work(delegate { Awake(true); try { f.Work(); } finally { Awake(false); } },
                delegate
                {
                    writing = false; Calm(); if (only) { Opened(f.WasOpen); return; }
                    int n = (int)Store.Settings.Number("flashed") + 1; Store.Keep("flashed", n.ToString()); Finished(all, DateTime.UtcNow - from, n, f);
                },
                delegate(Trouble t) { writing = false; Calm(); Stopped(t, f.Touched); });
        }

        static Grid Wrap(FrameworkElement e, double width) { Grid g = new Grid { Width = width, Height = 26 }; e.HorizontalAlignment = HorizontalAlignment.Center; e.VerticalAlignment = VerticalAlignment.Center; g.Children.Add(e); return g; }

        static UIElement Note(Need n)
        {
            if (n == Need.Nothing) return Ui.Card(Ui.Beside(Ui.Icon("\uE88E", 22, "Blue"), Ui.Text("**לא מנתקים את הכבל** ולא לוחצים על הטלפון, עד שהתוכנה אומרת שהיא סיימה.", 16), 14), "BlueSoft", "BlueSoft", 15);
            FrameworkElement icon = Ui.Circle(n == Need.VolumeUp ? "\uE995" : "\uE7BA", 58, "Card", "Warn"); Ui.Pulse(icon);
            string text = n == Need.VolumeUp
                ? (Kind.Now == Kind.F21 ? "**עכשיו בטלפון: לוחצים פעם אחת על המקש למעלה (▲).**\nעל המסך שלו כתוב " + Ui.En("Unlock bootloader?") + " ובקשה ללחוץ על " + Ui.En("Volume UP") + ". ב־F21 זה המקש למעלה. זה קורה פעם אחת בכל טלפון."
                    : "**עכשיו בטלפון: לוחצים פעם אחת על כפתור הגברת העוצמה.**\nעל המסך שלו כתוב " + Ui.En("Unlock bootloader?") + " והכפתור הזה הוא „כן”. זה קורה פעם אחת בכל טלפון.")
                : Kind.Now == Kind.F21 ? "**הטלפון לא עבר בעצמו, ועוזרים לו:** משאירים אותו מחובר ומחזיקים את כפתור ההפעלה כ־15 שניות, עד שהוא נדלק מחדש. התוכנה תכניס אותו למצב צריבה."
                : "**הטלפון לא עבר בעצמו, ועוזרים לו:** מחזיקים הגברת עוצמה וכפתור הפעלה עד שמופיע תפריט. בהגברת העוצמה מגיעים ל־" + Ui.En("Fastboot Mode") + ", ובהחלשת העוצמה בוחרים.";
            return Ui.Card(Ui.Beside(icon, Ui.Text(text, 17), 18), "WarnSoft", "Warn", 18);
        }

        void Stopped(Trouble t, bool touched)
        {
            Backup safe = Back.Of(phone.Serial);
            System.Media.SystemSounds.Exclamation.Play();
            Show(PFlash, t.Title, "", Ui.Stack(14, Ui.Card(Ui.Beside(Ui.Circle("\uE7BA", 54, "Bad", "BadSoft"), Ui.Text(t.Help, 17), 18), "Card", "Line", 24),
                touched && only ? Ui.Card(Ui.Beside(Ui.Icon("\uE88E", 22, "Blue"), Ui.Text("**הטלפון לא התקלקל.** מה שהיה בו אולי כבר נמחק, והוא עולה עם המערכת שלו כמו חדש.", 16), 14), "BlueSoft", "BlueSoft", 15) : touched ? Ui.Card(Ui.Beside(Ui.Icon("\uE88E", 22, "Blue"), Ui.Text("**הטלפון לא התקלקל.** גם אם הוא לא עולה עכשיו, מצב הצריבה שלו עובד, וצריבה נוספת מהתחלה מתקנת את זה." + (safe != null ? " **מה שנשמר ממנו נמצא במחשב,** ויחזור אליו בסוף הצריבה הבאה." : ""), 16), 14), "BlueSoft", "BlueSoft", 15) : null), Report(),
                Ui.Button("ניסיון נוסף", "Button", delegate { flashedBefore = touched; Connect(); }, "again"), Ui.Button("בדיקה ותיקון", "Second", Doctor, "doctor"), Ui.Button("להתחלה", "Second", Begin, "home"));
        }

        // ---------- 6: the end ----------
        void Finished(bool all, TimeSpan took, int count, Flasher f)
        {
            bool? packed = f.Packed; Backup kept = f.Kept; Trouble bad = f.NotBack; bool up = kept != null && bad == null;
            UIElement things = kept == null ? null : up ? Ui.Card(Ui.Beside(Ui.Icon("\uE73E", 22, "Good"), Ui.Text("**חזרו לטלפון:** " + kept.Names(false) + ". הם נמחקו מהמחשב הזה.", 15), 14), "GoodSoft", "GoodSoft", 15)
                : Ui.Card(Ui.Beside(Ui.Icon("\uE7BA", 22, "Warn"), Ui.Text("**" + bad.Title + ".** " + bad.Help, 15), 14), "WarnSoft", "Warn", 15);
            List<PackApp> apps = packed == null ? new List<PackApp>() : Pack.All().FindAll(delegate(PackApp a) { return a.Package != Pack.Shop && !f.Left.Exists(delegate(PackApp x) { return x.Package == a.Package; }); }); string names = "", left = ""; foreach (PackApp a in apps) names += (names == "" ? "" : ", ") + "\u200F" + a.Title + "\u200F";
            UIElement more = packed == null || names == "" && packed == true ? null : packed == true ? Ui.Card(Ui.Beside(Ui.Icon(AppIcon, 22, "Blue"), Ui.Text("**בגרסה כשרה יופיעו לבד גם:** " + names + ".", 15), 14), "BlueSoft", "BlueSoft", 15)
                : Ui.Card(Ui.Beside(Ui.Icon("\uE7BA", 22, "Warn"), Ui.Text("**האפליקציות שבחרתם לא נכנסו:** אין בטלפון הזה מספיק מקום להן. כל השאר עובד כרגיל.", 15), 14), "WarnSoft", "Warn", 15);
            foreach (PackApp a in f.Left) if (a.Package != Pack.Shop) left += (left == "" ? "" : ", ") + "\u200F" + a.Title + "\u200F";
            if (packed == true && left != "") more = Ui.Stack(12, more, Ui.Card(Ui.Beside(Ui.Icon("\uE7BA", 22, "Warn"), Ui.Text("**לא נכנסו, כי בטלפון הזה פחות מקום:** " + left + ".", 15), 14), "WarnSoft", "Warn", 15));
            System.Media.SystemSounds.Asterisk.Play();
            StackPanel what = all ? Ui.Stack(13,
                    up ? Do(1, "**מנתקים את הכבל.** הטלפון כבר עלה.") : bad != null ? Do(1, "**הכבל נשאר מחובר,** עד שמה שנשמר חוזר.") : Do(1, "**מנתקים את הכבל.** הטלפון עולה עכשיו. בפעם הראשונה זה לוקח עד " + (Kind.Now == Kind.F21 ? 8 : 5) + " דקות."),
                    Do(2, (bad != null ? "**ורק אחר כך בוחרים גרסה.**" : "**בוחרים גרסה.**") + " על הטלפון מופיע מסך לבחירת הגרסה, ומשם ממשיכים עם הלקוח."))
                : Ui.Stack(13, Do(1, "**מנתקים את הכבל.** הטלפון עולה עם המערכת החדשה, ועם כל מה שהיה בו."));
            string counted = count == 1 ? "זה הטלפון הראשון שנצרב במחשב הזה." : "נצרבו במחשב הזה " + count + " טלפונים.";
            Show(PDone, bad != null ? "הטלפון נצרב, ומה שנשמר עוד לא חזר" : all ? "הטלפון מוכן" : "הטלפון מעודכן", use.Title + " נצרב בהצלחה, " + App.Time(took.TotalSeconds) + ". " + counted,
                Ui.Stack(16, Ui.Card(Ui.Beside(Ui.Circle("\uE73E", 92, "Good", "GoodSoft"), what, 28), "Card", "Line", 28), things, more), Report(),
                bad != null ? Ui.Button("להחזיר עכשיו", "Button", delegate { Again(f, took, count); }, "give-now") : Ui.Button("טלפון נוסף", "Button", delegate { flashedBefore = false; Connect(); }, "another"),
                bad != null ? Ui.Button("להמשיך בלי זה", "Second", delegate { Work(f.GiveUp, Begin, delegate { Begin(); }); }, "give-up") : Ui.Button("סיום", "Second", Close, "finish"));
        }
        void Again(Flasher f, TimeSpan took, int count)
        {
            Store.Step p = Filling("מחזיר לטלפון את מה שנשמר", "הטלפון נשאר מחובר בכבל.", delegate { f.Later = true; }); int mine = turn;
            f.Say = delegate(int i, double part, string text) { p(i == Flasher.Wake ? "מחכה לטלפון…" : text, i == Flasher.Wake ? 0 : part, i == Flasher.Wake ? text : ""); };
            Work(delegate { f.GiveBack(delegate { return mine != turn; }); }, delegate { Calm(); Finished(true, took, count, f); }, delegate(Trouble t) { Calm(); Wrong(t, Begin); });
        }
    }
}
