// The apps for phones that cannot install any: chosen once, and in every phone that is flashed after that.
using System;
using System.Collections.Generic;
using System.Threading;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Media;

namespace F25Flasher
{
    public sealed partial class MainWindow
    {
        const string AppIcon = "\uE71D";

        void Apps()
        {
            List<PackApp> all = Pack.All(); StackPanel list = new StackPanel();
            foreach (PackApp x in all)
            {
                PackApp a = x;
                StackPanel tabs = new StackPanel { Orientation = Orientation.Horizontal };
                foreach (string e in new string[] { Pack.Both, Pack.Player, Pack.Camera })
                {
                    string mine = e; RadioButton b = new RadioButton { Content = e == Pack.Both ? "כל הכשרות" : e == Pack.Player ? "רק עם נגן" : "רק עם מצלמה", Style = (Style)Ui.Look["Tab"], FontSize = 13, IsChecked = a.Editions == e };
                    AutomationProperties.SetAutomationId(b, (e == Pack.Both ? "both-" : e == Pack.Player ? "player-" : "camera-") + a.Package);
                    b.Checked += delegate { Pack.For(a, mine); }; tabs.Children.Add(b);
                }
                FrameworkElement which = a.Package == Pack.Shop ? (FrameworkElement)Ui.Text("רק בגרסת KosherPlay", 13, "Soft") : new Border { Background = (Brush)new BrushConverter().ConvertFrom("#E3E9F5"), CornerRadius = new CornerRadius(11), Padding = new Thickness(3), Child = tabs };
                TextBlock name = Ui.Text("**" + a.Title + "**", 16), more = Ui.Text(Ui.En(a.Version) + "\u200F  ·  \u200F" + App.Size(a.Size), 13, "Soft");
                name.TextWrapping = more.TextWrapping = TextWrapping.NoWrap; name.TextTrimming = more.TextTrimming = TextTrimming.CharacterEllipsis; name.ToolTip = a.Title;
                FrameworkElement row = Ui.Beside(Ui.Circle(AppIcon, 38, "Blue", "BlueSoft"), Ui.Stack(0, name, more), 14,
                    Ui.Line(12, which, Ui.Button("הסרה", "Link", delegate { Pack.Drop(a); Apps(); }, "remove-" + a.Package)));
                if (list.Children.Count > 0) row.Margin = new Thickness(0, 14, 0, 0);
                list.Children.Add(row);
            }
            UIElement inside = all.Count > 0 ? Ui.Card(list, "Card", "Line", 20)
                : Ui.Card(Ui.Beside(Ui.Circle(AppIcon, 54, "Blue", "BlueSoft"), Ui.Text("**עוד אין כאן אפליקציות.** אפשר להעתיק אותן מכל טלפון שהן כבר מותקנות בו, למשל לוח שנה, פתקים וסידור.", 17), 18), "Card", "Line", 24);
            Show(PVersion, "אפליקציות לטלפון", "מותקנות לבד בכל טלפון שנצרב כאן, לפי הגרסה שנבחרה בו. אי אפשר להסיר אותן, והן חוזרות גם אחרי איפוס.", inside, Report(),
                Ui.Button("הוספה מטלפון", "Button", FromPhone, "from-phone"), Ui.Button("הוספה מקובץ", "Second", FromFile, "from-file"), Ui.Button("חזרה", "Second", Begin, "back"));
        }

        void FromFile()
        {
            Microsoft.Win32.OpenFileDialog d = new Microsoft.Win32.OpenFileDialog { Title = "קובץ של אפליקציה", Filter = "אפליקציה|*.apk;*.apks;*.xapk;*.apkm;*.apk+;*.apk_|הכול|*.*", Multiselect = true };
            if (d.ShowDialog(this) == true) FromFile(d.FileNames);
        }
        public void FromFile(string[] files)
        {
            Filling("מוסיף את האפליקציה", "", Apps);
            Work(delegate { Pack.Add(files, Pack.Both); }, delegate { Calm(); Apps(); }, delegate(Trouble t) { Calm(); NoApp(t); });
        }

        void NoApp(Trouble t)
        {
            System.Media.SystemSounds.Exclamation.Play();
            Show(PVersion, t.Title, "", Ui.Card(Ui.Beside(Ui.Circle("\uE7BA", 54, "Bad", "BadSoft"), Ui.Text(t.Help, 17), 18), "Card", "Line", 24), Report(), Ui.Button("חזרה לרשימה", "Button", Apps, "apps"));
        }

        // ---------- from a phone that has them ----------
        void FromPhone()
        {
            if (!Tools.Ready)
            {
                Store.Step p = Filling("מכין את המחשב", "פעם אחת בלבד: מוריד מגוגל את הכלים שמדברים עם הטלפון.", delegate { Calm(); Apps(); });
                Work(delegate { Tools.Fetch(p); }, delegate { Calm(); FromPhone(); }, delegate(Trouble t) { Calm(); NoApp(t); }); return;
            }
            ContentControl state = new ContentControl { Focusable = false };
            int mine = Show(PVersion, "מאיזה טלפון להעתיק?", "כל טלפון שהאפליקציות מותקנות בו, גם הטלפון שלכם. שום דבר בו לא משתנה, והנתונים שלו לא מועתקים.", Ui.Stack(14,
                Ui.Card(Ui.Stack(13, Do(1, "**בטלפון ההוא:** הגדרות ← מידע על הטלפון, ולוחצים שבע פעמים ברצף על **מספר Build**."),
                    Do(2, "**הגדרות ← מערכת ← אפשרויות למפתחים**, ומדליקים **ניפוי באגים ב־USB** \u200F(" + Ui.En("USB debugging") + ")\u200F."),
                    Do(3, "**מחברים אותו למחשב** בכבל USB, ומאשרים בו את השאלה שמופיעה.")), "Card", "Line", 22), state), Report(), Ui.Button("חזרה", "Second", Apps, "back"));
            Mode shown = Mode.None; state.Content = AppsState(shown);
            Thread look = new Thread(delegate()
            {
                while (mine == turn)
                {
                    Phone n;
                    try { n = Look.Now(); } catch (Trouble e) { On(delegate { if (mine == turn) NoApp(e); }); return; } catch (Exception e) { App.Log("looking for a phone: " + e); n = new Phone(); }
                    if (n.Mode == Mode.Android) { On(delegate { if (mine == turn) Reading(n.Serial); }); return; }
                    On(delegate { if (mine == turn && n.Mode != shown) { shown = n.Mode; state.Content = AppsState(shown); } });
                    Thread.Sleep(Tools.Fixed != null ? 60 : 1200);
                }
            }) { IsBackground = true };
            look.Start();
        }
        UIElement AppsState(Mode m)
        {
            string text = m == Mode.NoDebugging ? "**הטלפון מחובר, אבל „ניפוי באגים ב־USB” עוד לא דולק** (שלב 2)." : m == Mode.Unauthorized ? "**מסתכלים על הטלפון:** יש שם שאלה אם לאשר את המחשב. לוחצים „אישור”."
                : m == Mode.Many ? "**מחובר יותר מטלפון אחד.** משאירים רק את הטלפון שממנו מעתיקים." : m == Mode.Fastboot || m == Mode.Fastbootd || m == Mode.Recovery ? "**הטלפון במצב צריבה.** מפעילים אותו כרגיל ומחכים שיעלה." : null;
            return text == null ? Ui.Card(Ui.Beside(Ui.Dots("Blue"), Ui.Text("**מחכה לטלפון…** ברגע שהוא יחובר התוכנה תמשיך בעצמה.", 16), 16), "BlueSoft", "BlueSoft", 16)
                : Ui.Card(Ui.Beside(Ui.Icon("\uE7BA", 22, "Warn"), Ui.Text(text, 16), 16), "WarnSoft", "WarnSoft", 16);
        }

        void Reading(string serial)
        {
            List<PackApp> found = null; Store.Step p = Filling("קורא אילו אפליקציות מותקנות", "זה לוקח פחות מדקה. לא מנתקים את הכבל.", delegate { Calm(); Apps(); });
            Work(delegate { found = Pack.On(serial, delegate(int i, int n) { return p("קורא את הרשימה", (double)i / n, i + " מתוך " + n); }); },
                delegate { Calm(); if (found.Count == 0) NoApp(new Trouble("לא נמצאו אפליקציות", "בטלפון הזה לא הותקנה שום אפליקציה חוץ מאלה שבאו איתו.")); else Choose(serial, found); }, delegate(Trouble t) { Calm(); NoApp(t); });
        }

        void Choose(string serial, List<PackApp> found)
        {
            StackPanel list = new StackPanel(); List<PackApp> want = new List<PackApp>(); Button add = null;
            foreach (PackApp x in found)
            {
                PackApp a = x; CheckBox b = new CheckBox { Style = (Style)Ui.Look["Tick"], Content = Ui.Text("**" + a.Title + "**" + (a.Version == "" ? "" : "\u200F  ·  \u200F" + Ui.En(a.Version)), 16), Margin = new Thickness(0, 0, 0, 8) };
                AutomationProperties.SetAutomationId(b, "app-" + a.Package);
                RoutedEventHandler turned = delegate { if (b.IsChecked == true) want.Add(a); else want.Remove(a); add.IsEnabled = want.Count > 0; add.Content = want.Count > 0 ? "הוספה (" + want.Count + ")" : "הוספה"; };
                b.Checked += turned; b.Unchecked += turned; list.Children.Add(b);
            }
            add = Ui.Button("הוספה", "Button", delegate { Copy(serial, want); }, "add"); add.IsEnabled = false;
            Show(PVersion, "אילו אפליקציות להוסיף?", "אלה האפליקציות שמותקנות בטלפון שחיברתם.", list, Report(), add, Ui.Button("ביטול", "Second", Apps, "cancel"));
        }

        void Copy(string serial, List<PackApp> want)
        {
            Store.Step p = Filling("מעתיק את האפליקציות", "לא מנתקים את הכבל.", delegate { Calm(); Apps(); });
            Work(delegate { for (int i = 0; i < want.Count; i++) { if (!p(want[i].Title, (double)i / want.Count, (i + 1) + " מתוך " + want.Count)) throw new OperationCanceledException(); Pack.Take(serial, want[i]); } },
                delegate { Calm(); Apps(); }, delegate(Trouble t) { Calm(); NoApp(t); });
        }
    }
}
