// A phone in any state: where it stands, what is wrong, and what to do. And the way back of one that does not start any more:
// the full version of the maker, and from there to ours.
using System;
using System.Collections.Generic;
using System.IO;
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
        // ---------- only the lock ----------
        void Opened(bool was)
        {
            Phone p = phone; System.Media.SystemSounds.Asterisk.Play();
            Show(PDone, was ? "הטלפון הזה כבר פתוח" : "הנעילה של היצרן נפתחה", was ? "אין צורך לפתוח אותו שוב, ושום דבר בו לא השתנה." : "הטלפון עולה עכשיו עם המערכת שלו, כמו חדש. בפעם הראשונה זה לוקח כמה דקות.",
                Ui.Card(Ui.Beside(Ui.Circle("\uE785", 92, "Good", "GoodSoft"), Ui.Stack(13, Do(1, "אפשר **לצרוב בו עכשיו את הגרסה שלנו**, בלי לפתוח שוב ובלי ללחוץ על כלום."), Do(2, "או **לנתק את הכבל**. הטלפון נשאר פתוח גם לפעם אחרת.")), 28), "Card", "Line", 28), Report(),
                Ui.Button("צריבת הגרסה שלנו", "Button", delegate { flashedBefore = p.Mode != Mode.Android; Ours(); }, "ours"), Ui.Button("טלפון נוסף", "Second", delegate { flashedBefore = false; Connect(); }, "another"), Ui.Button("להתחלה", "Second", Begin, "home"));
        }
        // to our version, with the one that is here; without one the first page brings it
        void Ours() { SystemVersion v = Store.Here(); if (v == null) Begin(); else Use(v); }

        // ---------- what is wrong with it ----------
        sealed class Finding { public string Icon = "\uE7BA", Brush = "Warn", Title, Text; public int Good, At = -1; public List<string> Do = new List<string>(); public Button[] Buttons = new Button[0]; }

        // how far a phone gets by itself. good: how many of these passed; at: the one where it stands
        static UIElement Road(Finding f)
        {
            string[] name = { "השבב", "תוכנת ההפעלה", "המערכת עולה", "הטלפון עובד" }; Grid g = new Grid();
            for (int i = 0; i < 4; i++)
            {
                g.ColumnDefinitions.Add(new ColumnDefinition()); bool ok = i < f.Good, here = i == f.At; string b = ok ? "Good" : !here ? "Soft" : f.Brush == "Good" ? "Blue" : f.Brush;
                StackPanel p = Ui.Stack(5, Ui.Circle(ok ? "\uE73E" : !here ? "\uE738" : b == "Blue" ? "\uE916" : b == "Bad" ? "\uE711" : "\uE7BA", 30, b, ok ? "GoodSoft" : here ? b + "Soft" : "Page"), Ui.Text(name[i], 13, here || ok ? "Ink" : "Soft", here));
                ((TextBlock)p.Children[1]).HorizontalAlignment = HorizontalAlignment.Center; Grid.SetColumn(p, i); g.Children.Add(p);
            }
            AutomationProperties.SetAutomationId(g, "road"); return g;
        }

        Finding About(Stage s, Phone p, Action catchIt)
        {
            Finding f = new Finding(); bool small = p.Is == Kind.F21 || p.Is == null && Kind.Now == Kind.F21;
            Button back = Ui.Button("חזרה", "Second", Begin, "back"), maker = Ui.Button("גרסת היצרן", "Second", delegate { FactoryPage(Model.Of(p)); }, "maker"), makerNow = Ui.Button("תיקון עם גרסת היצרן", "Button", delegate { FactoryPage(Model.Of(p)); }, "maker"),
                ours = Ui.Button("צריבת הגרסה שלנו", "Button", delegate { flashedBefore = p.Mode != Mode.Android; if (p.Is != null) Take(p.Is, false); Ours(); }, "ours"), open = Ui.Button("פתיחת הנעילה", "Second", delegate { if (p.Is != null) Take(p.Is, false); UnlockOnly(); }, "unlock");
            string off = small ? "מחזיקים את כפתור ההפעלה 15 שניות, או מוציאים את הסוללה ומחזירים" : "מחזיקים את כפתור ההפעלה 15 שניות";
            string who = p.Is == null ? "" : p.Newer ? "Qin F21 Pro עם שקע אדום" : p.Is.Name;
            switch (s)
            {
                case Stage.Nothing:
                    f.Title = "המחשב לא רואה שום טלפון"; f.Text = "הטלפון כבוי, הסוללה שלו ריקה, או שהכבל לא מעביר נתונים.";
                    f.Do.Add("**מחליפים כבל,** ומחברים ליציאת USB שמאחורי המחשב. יש כבלים שרק מטעינים."); f.Do.Add("**מטעינים את הטלפון במטען רגיל** חצי שעה, ומחברים שוב."); f.Do.Add("**" + off + "** בזמן שהוא מחובר. גם אם המסך נשאר שחור, התוכנה רואה אם הוא מנסה להתחיל.");
                    f.Do.Add("עדיין כלום? הכבל והסוללה בסדר, ורק אז חושדים בשקע הטעינה או בלוח של הטלפון. את זה תוכנה לא מתקנת."); f.Buttons = new Button[] { back }; break;
                case Stage.NoDriver:
                    f.Title = "ל־Windows חסר מנהל ההתקן של הטלפון"; f.Text = "הטלפון עצמו במצב צריבה ותקין. חסר רק הרכיב במחשב שמדבר איתו."; f.Good = 2; f.Buttons = new Button[] { Ui.Button("התקנה", "Button", delegate { PutDriver(Doctor); }, "driver"), back }; break;
                case Stage.NoPort:
                    f.Title = "ל־Windows אין חיבור לתוכנת ההפעלה של הטלפון"; f.Text = "הטלפון נראה במחשב, אבל Windows לא יודע לדבר איתו."; f.Good = 1; f.At = 1;
                    f.Do.Add("**מחכים דקה,** מנתקים את הכבל ומחברים שוב. בפעם הראשונה Windows מתקין את זה לבד."); f.Do.Add("**לא עזר?** מתקינים את מנהלי ההתקן של MediaTek, אותם אלה שצריך ל־SP Flash Tool."); f.Buttons = new Button[] { back }; break;
                case Stage.Many: f.Title = "מחובר יותר מטלפון אחד"; f.Text = "משאירים מחובר רק את הטלפון שבודקים."; f.Buttons = new Button[] { back }; break;
                case Stage.Chip:
                    f.Icon = "\uE90F"; f.Brush = "Bad"; f.Good = 1; f.At = 1; f.Title = "תוכנת ההפעלה של הטלפון חסרה או פגומה"; f.Text = "עונה רק השבב עצמו. זה מה שקוראים לו „טלפון מת”, ובדרך כלל אפשר לתקן אותו בצריבה של הגרסה המלאה של היצרן.";
                    f.Do.Add("**בודקים שלא לוחצים על שום כפתור.** כפתור לחוץ או תקוע גורם לטלפון תקין להיראות כך."); f.Do.Add("**צורבים את גרסת היצרן,** ואחריה את הגרסה שלנו."); f.Buttons = new Button[] { makerNow, back }; break;
                case Stage.Starting: f.Icon = "\uE916"; f.Brush = "Blue"; f.Good = 1; f.At = 1; f.Title = "הטלפון מתחיל לעלות…"; f.Text = "מחכים לראות עד לאן הוא מגיע. זה לוקח עד דקה."; f.Buttons = new Button[] { back }; break;
                case Stage.Loop:
                    f.Icon = "\uE777"; f.Brush = "Bad"; f.Good = 2; f.At = 2; f.Title = "הטלפון מתחיל ונופל, שוב ושוב"; f.Text = "תוכנת ההפעלה שלו עובדת, אבל המערכת לא עולה. גם סוללה ריקה נראית כך.";
                    f.Do.Add("**מטעינים חצי שעה במטען רגיל.** אם הוא עולה אחר כך, הכול בסדר."); f.Do.Add("**לא עלה?** לוחצים „מצב צריבה”. התוכנה תופסת אותו ברגע שהוא מתעורר, ומשם צורבים אותו מחדש.");
                    f.Buttons = new Button[] { Ui.Button("מצב צריבה", "Button", catchIt, "catch"), maker, back }; break;
                case Stage.Bootloader:
                    f.Icon = "\uE73E"; f.Brush = p.Newer && p.Unlocked != true ? "Warn" : "Good"; f.Good = 2; f.At = 2; f.Title = who == "" ? "טלפון לא מוכר במצב צריבה" : who + " במצב צריבה"; f.Buttons = new Button[] { ours, open, maker, back };
                    f.Text = "תוכנת ההפעלה שלו תקינה, והוא " + (p.Unlocked == true ? "**פתוח** לצריבה." : "**נעול** בידי היצרן.") + (p.BatteryGood == false ? " **הסוללה חלשה,** וצריך לטעון אותו קודם." : "");
                    if (p.Unlocked == true) f.Buttons = new Button[] { ours, Restart(p), maker, back };
                    if (p.Newer && p.Unlocked != true) { f.Icon = "\uE7BA"; f.Text = "תוכנת ההפעלה שלו תקינה, והוא **נעול.** את הדגם הזה אי אפשר לפתוח מכאן, כי הוא מבקש כפתור שאין לו. אפשר להחזיר אותו לגרסת היצרן."; f.Buttons = new Button[] { Restart(p), maker, back }; }
                    else if (p.Is == null) { f.Brush = "Warn"; f.Icon = "\uE7BA"; f.Text = "הוא מזדהה בשם " + Ui.En(p.Product == "" ? "?" : p.Product) + ". התוכנה מתאימה ל־Qin F25 ול־Qin F21 Pro בלבד, ולא תכתוב אליו כלום."; f.Buttons = new Button[] { Restart(p), back }; }
                    else f.Do.Add("**הטלפון הגיע לכאן לבד, כשניסו להדליק אותו?** המערכת שלו לא עולה, וצריבה מתקנת את זה.");
                    break;
                case Stage.Middle: f.Good = 2; f.At = 2; f.Title = "צריבה קודמת נקטעה באמצע"; f.Text = "הטלפון תקין, ומחכה שיצרבו אותו שוב מההתחלה."; f.Buttons = new Button[] { ours, back }; break;
                case Stage.Recovery:
                    f.Good = 2; f.At = 2; f.Title = "הטלפון עומד במצב שחזור"; f.Text = "תוכנת ההפעלה תקינה. לשם הוא מגיע כשהמערכת לא הצליחה לעלות, או כשנכנסו אליו בכוונה.";
                    f.Do.Add("**בטלפון:** בוחרים " + Ui.En("Reboot system now") + ". אם הוא עולה, הכול בסדר."); f.Do.Add("**חוזר לכאן?** המערכת שלו פגומה, וצריבה מחדש מתקנת את זה."); f.Buttons = new Button[] { ours, maker, back }; break;
                case Stage.Rising: f.Icon = "\uE916"; f.Brush = "Blue"; f.Good = 2; f.At = 2; f.Title = "הטלפון עולה עכשיו"; f.Text = "אחרי צריבה, הפעם הראשונה לוקחת כמה דקות. לא עושים כלום."; f.Buttons = new Button[] { back }; break;
                case Stage.Stuck:
                    f.Icon = "\uE777"; f.Brush = "Bad"; f.Good = 2; f.At = 2; f.Title = "הטלפון נתקע בעלייה"; f.Text = "הוא עולה כבר יותר מחמש דקות ולא מסיים."; f.Do.Add("**מפעילים אותו מחדש פעם אחת:** " + off + "."); f.Do.Add("**נתקע שוב?** צורבים מחדש. אם בטלפון כבר הגרסה שלנו, אפשר לבחור שם „עדכון בלבד”, ושום דבר לא נמחק."); f.Buttons = new Button[] { ours, maker, back }; break;
                case Stage.Closed:
                    f.Icon = "\uE8EA"; f.Brush = "Blue"; f.Good = 3; f.At = 3; f.Title = "הטלפון דולק, ועוד לא מדבר עם המחשב"; f.Text = "המערכת שלו עלתה. כדי לבדוק אותו או לצרוב אותו מדליקים בו ניפוי באגים.";
                    f.Do.Add("**הגדרות ← מידע על הטלפון,** ולוחצים שבע פעמים ברצף על **מספר Build**."); f.Do.Add("**הגדרות ← מערכת ← אפשרויות למפתחים,** ומדליקים **ניפוי באגים ב־USB** \u200F(" + Ui.En("USB debugging") + ")\u200F."); f.Do.Add("**המסך תקוע ואי אפשר להיכנס להגדרות?** מכבים אותו (" + off + ") ומחברים אותו כבוי, אחרי שלוחצים כאן „מצב צריבה”.");
                    f.Buttons = new Button[] { Ui.Button("מצב צריבה", "Second", catchIt, "catch"), back }; break;
                case Stage.Asks: f.Icon = "\uE8EA"; f.Brush = "Blue"; f.Good = 3; f.At = 3; f.Title = "הטלפון שואל אם לאשר את המחשב"; f.Text = "על המסך שלו מופיעה שאלה. מסמנים „תמיד” ולוחצים **אישור**."; f.Buttons = new Button[] { back }; break;
                case Stage.Offline: f.Icon = "\uE916"; f.Brush = "Blue"; f.Good = 2; f.At = 2; f.Title = "הטלפון מתחבר…"; f.Text = "אם זה נמשך, מנתקים את הכבל ומחברים שוב."; f.Buttons = new Button[] { back }; break;
                case Stage.Runs:
                    f.Icon = "\uE73E"; f.Brush = "Good"; f.Good = 4; f.Title = (who == "" ? "הטלפון" : who) + " דולק ועובד"; f.Buttons = new Button[] { ours, back };
                    f.Text = (p.Ours ? "כבר עם המערכת שלנו, עדכון " + p.Update + "." : "אנדרואיד " + p.Release + ", " + (p.Unlocked == true ? "**פתוח** לצריבה." : "**נעול** בידי היצרן.")) + (p.Battery >= 0 ? " סוללה " + p.Battery + "%." : "");
                    if (!p.Ours && p.Unlocked != true) f.Buttons = new Button[] { ours, open, back };
                    if (p.Newer && !p.Ours && p.Unlocked != true) { f.Text += " את הדגם הזה אי אפשר לפתוח מכאן, כי הוא מבקש כפתור שאין לו."; f.Buttons = new Button[] { back }; } else if (p.Is == null) { f.Text = "זה דגם שהתוכנה לא מכירה. היא מתאימה ל־Qin F25 ול־Qin F21 Pro."; f.Buttons = new Button[] { back }; }
                    break;
                default: f.Icon = "\uE8EA"; f.Brush = "Blue"; f.Title = "מחברים את הטלפון למחשב"; f.Text = "בכל מצב שהוא: דולק, כבוי, תקוע או מת. התוכנה תגיד איפה הוא עומד."; f.Buttons = new Button[] { Ui.Button("גרסת היצרן", "Second", delegate { FactoryPage(null); }, "maker"), back }; break;
            }
            return f;
        }

        Button Restart(Phone p) { return Ui.Button("הפעלה מחדש", "Second", delegate { string s = p.Serial; Work(delegate { Cli.Fastboot(20, "-s", s, "reboot"); }, Doctor, delegate { Doctor(); }); }, "restart"); }

        void Doctor() { only = false; Ready(Examine); }
        void Examine()
        {
            ContentControl state = new ContentControl { Focusable = false }; bool caught = false; int mine = 0;
            mine = Show(PConnect, "בדיקה ותיקון של טלפון", "", state, Report());
            Stage shown = (Stage)(-1); string was = "";
            Action<Stage, Phone> say = delegate(Stage s, Phone p)
            {
                string now = s + " " + p.Serial + p.Unlocked + p.Battery; if (now == was) return; was = now;
                if (s != shown) App.Log("it stands at: " + s); shown = s;
                Finding f = About(s, p, delegate { caught = true; was = ""; state.Content = Catching(); Live(Ui.Button("עצירה", "Second", Doctor, "stop")); });
                if (caught && (s == Stage.Loop || s == Stage.Starting || s == Stage.Waiting || s == Stage.Nothing || s == Stage.Closed)) return;
                caught = false; StackPanel list = new StackPanel(); int n = 0; foreach (string x in f.Do) { FrameworkElement e = (FrameworkElement)Do(++n, x); e.Margin = new Thickness(0, n == 1 ? 0 : 11, 0, 0); list.Children.Add(e); }
                state.Content = Ui.Stack(14, Ui.Card(Ui.Stack(18, Ui.Beside(Ui.Circle(f.Icon, 58, f.Brush, f.Brush + "Soft"), Ui.Stack(3, Ui.Text(f.Title, 20, "Ink", true), Ui.Text(f.Text, 16)), 18), Road(f)), "Card", "Line", 22), n == 0 ? null : n > 1 ? Ui.Card(list, "Card", "Line", 20) : Ui.Card(Ui.Beside(Ui.Icon("\uE88E", 22, "Blue"), Ui.Text(f.Do[0], 16), 14), "BlueSoft", "BlueSoft", 16));
                Live(f.Buttons);
            };
            say(Stage.Waiting, new Phone()); Watch w = new Watch(); FirstSeconds.Forget();
            Thread t = new Thread(delegate()
            {
                Phone known = null; Mode seen = Mode.None; DateTime read = DateTime.MinValue;
                while (mine == turn)
                {
                    Phone n;
                    try
                    {
                        n = Look.Now(); bool same = known != null && known.Serial == n.Serial && seen == n.Mode && (n.Mode != Mode.Android || known.Up) && DateTime.UtcNow - read < TimeSpan.FromSeconds(15); seen = n.Mode;
                        if (same) n = known; else if (n.Mode == Mode.Android || n.Mode == Mode.Fastboot || n.Mode == Mode.Fastbootd) { Look.Details(n); read = DateTime.UtcNow; }
                        known = n;
                    }
                    catch (Trouble e) { On(delegate { if (mine == turn) Wrong(e, Doctor); }); return; }
                    catch (Exception e) { App.Log("looking for a phone: " + e); n = new Phone(); }
                    Stage s = w.At(DateTime.UtcNow, n, FirstSeconds.Began(TimeSpan.FromMinutes(2)));
                    On(delegate { if (mine == turn) say(s, n); });
                    Thread.Sleep(Tools.Fixed != null ? 60 : 1000);
                }
            }) { IsBackground = true };
            t.Start();
            FirstSeconds.Listen(delegate { return mine == turn && caught; }, delegate { return mine == turn; });
        }
        UIElement Catching()
        {
            return Ui.Card(Ui.Beside(Ui.Dots("Blue"), Ui.Stack(3, Ui.Text("מחכה לרגע שבו הטלפון מתעורר", 20, "Ink", true),
                Ui.Text("משאירים אותו מחובר. הוא עדיין דולק או תקוע? מחזיקים את כפתור ההפעלה 15 שניות. ברגע שהוא מתחיל מחדש התוכנה מכניסה אותו למצב צריבה, ועל המסך שלו תופיע המילה FASTBOOT.", 16)), 18), "Card", "Line", 24);
        }

        // ---------- the full version of the maker ----------
        Model model;

        void FactoryPage(Model m)
        {
            if (m != null) model = m; if (model == null) model = Kind.Now == Kind.F21 ? Model.F21 : Model.F25; m = model;
            Func<UIElement> top = delegate
            {
                StackPanel tabs = new StackPanel { Orientation = Orientation.Horizontal };
                foreach (Model x in Model.All)
                {
                    Model mine = x; RadioButton b = new RadioButton { Content = Ui.En(x.Title.Split(',')[0]) + (x == Model.Red ? ", שקע אדום" : ""), Style = (Style)Ui.Look["Tab"], IsChecked = x == m };
                    AutomationProperties.SetAutomationId(b, "model-" + x.Id); b.Checked += delegate { FactoryPage(mine); }; tabs.Children.Add(b);
                }
                Border which = new Border { Background = (Brush)new BrushConverter().ConvertFrom("#E3E9F5"), CornerRadius = new CornerRadius(12), Padding = new Thickness(4), Child = tabs, HorizontalAlignment = HorizontalAlignment.Left };
                return Ui.Stack(12, which, m == Model.F25 ? null : Ui.Text("**מסתכלים בשקע הטעינה של הטלפון:** הפס שבפנים " + (m == Model.F21 ? "לא אדום" : "אדום") + ". גרסה של הדגם השני משביתה את הטלפון.", 15, "Warn"));
            };
            const string head = "תיקון עם גרסת היצרן", under = "הגרסה המלאה, עם כל מה שמפעיל את הטלפון. המספרים האישיים של הטלפון והכיול שלו לא משתנים, וכל השאר נמחק.";
            Func<Button> back = delegate { return Ui.Button("חזרה", "Second", Doctor, "back"); };
            Show(PCheck, head, under, Ui.Stack(14, top(), Ui.Card(Ui.Beside(Ui.Dots("Blue"), Ui.Text("מחפש גרסה במחשב…", 17), 18), "Card", "Line", 24)), Report(), back());
            Rom rom = null; Values there = null; string tool = null;
            Work(delegate { rom = Factory.Here(m); if (rom == null) there = Factory.Published(m); else tool = Factory.Tool(rom); }, delegate
            {
                Button folder = Ui.Button("בחירת תיקייה", there == null && rom == null ? "Button" : "Second", RomFolder, "rom-folder");
                UIElement card = rom != null ? Kept2("**" + Ui.En(rom.Title) + "**  ·  " + App.Size(rom.Size), "נמצאת במחשב, שלמה, ומתאימה ל־" + m.Title + ".", "\uE73E", "Good", Factory.Brought(rom) ? Ui.Button("מחיקה מהמחשב", "Link", delegate { DropRom(m); }, "rom-drop") : null)
                    : there != null ? Kept2("**" + (there["title"] == "" ? "גרסת היצרן" : Ui.En(there["title"])) + "**  ·  " + App.Size(there.Number("size")), "עוד לא במחשב. מורידים אותה רק כשצריך לתקן טלפון, ואפשר למחוק אותה אחר כך.", "\uE896", "Blue", null)
                    : Kept2("**עוד אין כאן גרסה של היצרן ל־" + m.Title + "**", "בוחרים את התיקייה שהגיעה מהיצרן, זו שטוענים ב־SP Flash Tool. לא גיבוי של טלפון אחר.", "\uE8B7", "Blue", null);
                UIElement tools = rom == null ? null : tool != null ? null : Kept2("**צריך גם את SP Flash Tool**", "זו תוכנת הצריבה של היצרן. בוחרים את התיקייה שלה במחשב (גרסה 5).", "\uE90F", "Warn", Ui.Button("בחירה", "Link", ToolFolder, "tool-folder"));
                Button next = rom != null ? Ui.Button("המשך", "Button", delegate { Consent(rom, tool); }, "next") : there != null ? Ui.Button("הורדה", "Button", delegate { FetchRom(m, there); }, "rom-download") : null;
                if (rom != null) next.IsEnabled = tool != null;
                Show(PCheck, head, under, Ui.Stack(14, top(), card, tools), Report(), next == null ? new Button[] { folder, back() } : new Button[] { next, folder, back() });
            }, delegate(Trouble t) { NoRom(t); });
        }
        static UIElement Kept2(string first, string second, string icon, string brush, FrameworkElement end) { return Ui.Card(Ui.Beside(Ui.Circle(icon, 54, brush, brush + "Soft"), Ui.Stack(2, Ui.Text(first, 18), Ui.Text(second, 15, "Soft")), 18, end), "Card", "Line", 22); }
        void NoRom(Trouble t)
        {
            System.Media.SystemSounds.Exclamation.Play();
            Show(PCheck, t.Title, "", Ui.Card(Ui.Beside(Ui.Circle("\uE7BA", 54, "Bad", "BadSoft"), Ui.Text(t.Help, 17), 18), "Card", "Line", 24), Report(), Ui.Button("חזרה", "Button", delegate { FactoryPage(null); }, "back"));
        }

        static string Folder(string what)
        {
            using (System.Windows.Forms.FolderBrowserDialog d = new System.Windows.Forms.FolderBrowserDialog { Description = what, ShowNewFolderButton = false })
                return d.ShowDialog() == System.Windows.Forms.DialogResult.OK ? d.SelectedPath : null;
        }
        void RomFolder() { string d = Folder("התיקייה של גרסת היצרן ל־" + model.Title); if (d != null) UseRom(d); }
        void ToolFolder() { string d = Folder("התיקייה של SP Flash Tool"); if (d != null) UseSp(d); }
        public void UseRom(string dir) { Model m = model; Waiting("בודק את הגרסה"); Work(delegate { Factory.Choose(dir, m); }, delegate { FactoryPage(m); }, NoRom); }
        public void UseSp(string dir) { Model m = model; Waiting("בודק את התוכנה"); Work(delegate { Factory.ChooseTool(dir); }, delegate { FactoryPage(m); }, NoRom); }
        void Waiting(string word) { Show(PCheck, word, "", Ui.Card(Ui.Beside(Ui.Dots("Blue"), Ui.Text("רגע אחד…", 17), 18), "Card", "Line", 26), null); }
        void FetchRom(Model m, Values v)
        {
            Store.Step p = Filling("מוריד את גרסת היצרן", "פעם אחת בלבד. אם החיבור נקטע, ההורדה ממשיכה מאותו מקום.", delegate { Calm(); FactoryPage(m); });
            Work(delegate { Awake(true); try { Factory.Fetch(m, v, p); } finally { Awake(false); } }, delegate { Calm(); FactoryPage(m); }, delegate(Trouble t) { Calm(); NoRom(t); });
        }
        void DropRom(Model m) { Ask("למחוק מהמחשב את גרסת היצרן?", "היא תופסת הרבה מקום, ואפשר להוריד אותה שוב כשצריך.", Ui.Button("לא למחוק", "Button", delegate { cover.Visibility = Visibility.Collapsed; }, "stay"), Ui.Button("למחוק", "Second", delegate { Factory.Drop(m); FactoryPage(m); }, "drop-yes")); }

        void Consent(Rom rom, string tool)
        {
            string[] say = { "**הבנתי שכל מה שיש בטלפון נמחק,** ואי אפשר לשחזר את זה.", "**הטלפון הוא " + rom.Model.Title + ",** ולא דגם אחר" + (rom.Model == Model.F25 ? "." : ". בדקתי את הפס שבשקע הטעינה."), "**הטלפון שלי, או שבעל הטלפון ביקש את התיקון.**" };
            CheckBox[] box = new CheckBox[3]; Button go = Ui.Button("צריבת גרסת היצרן", "Danger", delegate { Burn(rom, tool); }, "go"); go.IsEnabled = false;
            RoutedEventHandler turned = delegate { go.IsEnabled = box[0].IsChecked == true && box[1].IsChecked == true && box[2].IsChecked == true; };
            for (int i = 0; i < 3; i++) { box[i] = new CheckBox { Style = (Style)Ui.Look["Tick"], Content = Ui.Text(say[i], 16) }; AutomationProperties.SetAutomationId(box[i], "agree-" + (i + 1)); box[i].Checked += turned; box[i].Unchecked += turned; }
            Show(PAgree, "הטלפון חוזר לגרסה של היצרן", "כמו ביום שיצא מהמפעל, עם " + Ui.En(rom.Title) + ". זה לוקח כ־10 דקות.", Ui.Stack(12, box[0], box[1], box[2],
                Ui.Text("היה בטלפון חשבון גוגל? אחרי התיקון הוא עלול לבקש את הסיסמה של אותו חשבון, וזה תקין: כך גוגל מגינה על טלפון שאבד.", 14, "Soft")), Report(), go, Ui.Button("חזרה", "Second", delegate { FactoryPage(null); }, "back"));
        }

        void Burn(Rom rom, string tool)
        {
            Ring ring = new Ring(196); TextBlock word = Ui.Text(" ", 15, "Soft"); word.TextAlignment = TextAlignment.Center; word.HorizontalAlignment = HorizontalAlignment.Center;
            StackPanel list = new StackPanel { VerticalAlignment = VerticalAlignment.Center }; ContentControl[] rows = new ContentControl[Factory.Steps.Length]; int now = -1, mine = 0; bool cut = false;
            Action<int> mark = delegate(int at)
            {
                for (int i = 0; i < rows.Length; i++)
                    rows[i].Content = Ui.Beside(i == at ? (FrameworkElement)Wrap(Ui.Dots("Blue"), 44) : i < at ? Wrap(Ui.Circle("\uE73E", 26, "Good", "GoodSoft"), 44) : Wrap(new System.Windows.Shapes.Ellipse { Width = 10, Height = 10, Fill = Ui.B("Line") }, 44), Ui.Text(Factory.Steps[i], 16, i > at ? "Soft" : "Ink", i == at), 10);
            };
            for (int i = 0; i < rows.Length; i++) { rows[i] = new ContentControl { Focusable = false, Margin = new Thickness(0, 0, 0, 9) }; list.Children.Add(rows[i]); }
            Grid g = new Grid(); g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(250) }); g.ColumnDefinitions.Add(new ColumnDefinition());
            StackPanel middle = Ui.Stack(12, ring, word); middle.VerticalAlignment = VerticalAlignment.Center; g.Children.Add(middle); Grid.SetColumn(list, 1); list.Margin = new Thickness(26, 0, 0, 0); g.Children.Add(list);
            ContentControl note = new ContentControl { Focusable = false }; bool f25 = rom.Model == Model.F25;
            UIElement how = Ui.Card(Ui.Stack(11, Do(1, "**מנתקים את הטלפון מהכבל ומכבים אותו.** תקוע? " + (f25 ? "מחזיקים את כפתור ההפעלה 15 שניות." : "מוציאים את הסוללה ומחזירים.")), Do(2, "**מחברים אותו כבוי למחשב,** ולא לוחצים על כלום. הצריבה מתחילה לבד."),
                Ui.Text("לא קרה כלום אחרי דקה? מנתקים, ומחברים שוב תוך כדי החזקה של " + (f25 ? "שני כפתורי העוצמה" : "המקש למעלה (▲)") + ".", 14, "Soft")), "BlueSoft", "BlueSoft", 16);
            mine = Show(PFlash, "מחזיר לגרסת היצרן", "", Ui.Stack(12, note, Ui.Card(g, "Card", "Line", 18)), null, Ui.Button("עצירה", "Second", delegate { Calm(); FactoryPage(null); }, "stop"));
            note.Content = how; mark(0); TaskbarItemInfo.ProgressState = TaskbarItemProgressState.Normal; Phone after = null;
            Action<int, double, string> say = delegate(int i, double part, string text)
            {
                On(delegate
                {
                    if (mine != turn) return;
                    if (i != now) { now = i; mark(i); note.Content = i == Factory.Wait ? how : Note(Need.Nothing); if (i != Factory.Wait) buttons.Children.Clear(); }
                    double all = i == Factory.Wait ? 0 : i == Factory.Meet ? 0.03 * part : i == Factory.Write ? 0.03 + 0.92 * part : 0.95 + 0.05 * part; ring.Value = Math.Max(ring.Value, all); if (text != "") word.Text = text; TaskbarItemInfo.ProgressValue = ring.Value;
                });
            };
            Work(delegate
            {
                Awake(true);
                try
                {
                    Factory.Burn(rom, tool, delegate { return mine != turn; }, delegate(int i, double part, string text) { if (i == Factory.Meet || i == Factory.Write) writing = true; say(i, part, text); }, delegate { cut = true; });
                    writing = false;
                    // it starts again, and is caught on its way: is its lock open? (The version of the maker does not change that)
                    say(Factory.End, 0.5, "בודק אם הוא פתוח לצריבה"); bool look = true; DateTime end = DateTime.UtcNow.AddSeconds(Tools.Fixed != null ? 6 : 75);
                    if (rom.Model.Kind != null)
                    {
                        FirstSeconds.Listen(delegate { return look && mine == turn; });
                        while (DateTime.UtcNow < end && mine == turn) { Phone n = Look.Now(); if (n.Mode == Mode.Fastboot) { Look.Details(n); after = n; break; } Thread.Sleep(Tools.Fixed != null ? 50 : 1000); }
                        look = false;
                        // the version was written to the first half; one that used the second half goes back
                        if (after != null && after.Slot == "b") App.Log("back to the first half: " + Cli.Fastboot(20, "-s", after.Serial, "set_active", "a").Text.Trim());
                        if (after != null && after.Unlocked != true) Cli.Fastboot(20, "-s", after.Serial, "reboot");
                    }
                }
                finally { writing = false; Awake(false); }
            }, delegate { Calm(); Repaired(rom, after); }, delegate(Trouble t) { Calm(); NotRepaired(t, rom, tool, cut); });
        }

        void NotRepaired(Trouble t, Rom rom, string tool, bool cut)
        {
            System.Media.SystemSounds.Exclamation.Play();
            Show(PFlash, t.Title, "", Ui.Stack(14, Ui.Card(Ui.Beside(Ui.Circle("\uE7BA", 54, "Bad", "BadSoft"), Ui.Text(t.Help, 17), 18), "Card", "Line", 24),
                cut ? Ui.Card(Ui.Beside(Ui.Icon("\uE88E", 22, "Blue"), Ui.Text("**אפשר לחזור על זה כמה פעמים שצריך.** השבב של הטלפון עונה תמיד, גם כשכל השאר לא עולה.", 16), 14), "BlueSoft", "BlueSoft", 15) : null), Report(),
                Ui.Button("ניסיון נוסף", "Button", delegate { Burn(rom, tool); }, "again"), Ui.Button("גרסה אחרת", "Second", delegate { FactoryPage(null); }, "other-rom"), Ui.Button("להתחלה", "Second", Begin, "home"));
        }

        void Repaired(Rom rom, Phone after)
        {
            System.Media.SystemSounds.Asterisk.Play(); bool open = after != null && after.Unlocked == true, can = rom.Model.Kind != null;
            StackPanel what = open ? Ui.Stack(13, Do(1, "**הטלפון פתוח לצריבה,** ומחכה עכשיו במצב צריבה. לא מנתקים אותו."), Do(2, "לוחצים **המשך לגרסה שלנו**. אין צורך לפתוח שוב כלום."))
                : Ui.Stack(13, Do(1, "**הטלפון עולה עכשיו עם גרסת היצרן.** בפעם הראשונה זה לוקח כמה דקות."), can ? Do(2, "**רוצים את הגרסה שלנו?** לוחצים „המשך”. התוכנה מראה מה להדליק בטלפון, פותחת את הנעילה וצורבת.") : Do(2, "לדגם הזה אין עדיין גרסה שלנו, והוא נשאר עם גרסת היצרן."));
            Button go = Ui.Button(open ? "המשך לגרסה שלנו" : "המשך", "Button", delegate { if (Kind.Now != rom.Model.Kind) Take(rom.Model.Kind, false); flashedBefore = open; Ours(); }, "ours"), end = Ui.Button(open ? "להשאיר את גרסת היצרן" : "סיום", "Second", delegate { if (open) { string s = after.Serial; Work(delegate { Cli.Fastboot(20, "-s", s, "reboot"); }, Begin, delegate { Begin(); }); } else Begin(); }, "home");
            Show(PDone, "הטלפון חזר לגרסת היצרן", Ui.En(rom.Title) + " נצרבה בהצלחה.", Ui.Card(Ui.Beside(Ui.Circle("\uE73E", 92, "Good", "GoodSoft"), what, 28), "Card", "Line", 28), Report(), can ? new Button[] { go, end } : new Button[] { end });
        }
    }
}
