// The window: a rail with the steps, one page at a time, and never more than one thing to do on it.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using System.Windows.Shell;

namespace F25Flasher
{
    public sealed partial class MainWindow : Window
    {
        static readonly string[] rail = { "הגרסה", "חיבור הטלפון", "בדיקת הטלפון", "אישור", "צריבה", "סיום" };
        const int PVersion = 0, PConnect = 1, PCheck = 2, PAgree = 3, PFlash = 4, PDone = 5;

        readonly StackPanel steps = new StackPanel();
        readonly Grid page = new Grid();
        readonly TextBlock title = Ui.Text("", 29, "Ink", true), sub = Ui.Text("", 16, "Soft");
        readonly ContentControl body = new ContentControl { Focusable = false };
        readonly StackPanel buttons = new StackPanel { Orientation = Orientation.Horizontal };
        readonly ContentControl aside = new ContentControl { Focusable = false, VerticalAlignment = VerticalAlignment.Center };
        readonly Grid cover = new Grid { Visibility = Visibility.Collapsed };
        Button close;

        SystemVersion here, newest, use;                      // on this computer; published; the one that will be flashed
        Phone phone;
        bool erase = true, writing;
        bool only;                                            // only the lock of the maker is opened: nothing is flashed
        int turn;                                             // grows with every page: work of a page that was left says nothing any more
        public int At;                                        // for the tests

        public MainWindow()
        {
            Title = App.Name; Width = 1080; Height = 720; MinWidth = 960; MinHeight = 660; FlowDirection = FlowDirection.RightToLeft; WindowStartupLocation = WindowStartupLocation.CenterScreen;
            FontFamily = new FontFamily("Segoe UI"); Background = Ui.B("Page"); UseLayoutRounding = true; Resources.MergedDictionaries.Add(Ui.Look);
            TextOptions.SetTextFormattingMode(this, TextFormattingMode.Ideal);
            WindowStyle = WindowStyle.None; ResizeMode = ResizeMode.CanResize;
            WindowChrome.SetWindowChrome(this, new WindowChrome { CaptionHeight = 38, ResizeBorderThickness = new Thickness(6), GlassFrameThickness = new Thickness(0, 0, 0, 1), CornerRadius = new CornerRadius(0), UseAeroCaptionButtons = false });
            TaskbarItemInfo = new TaskbarItemInfo();
            double work = SystemParameters.WorkArea.Height; if (work > 400 && Height > work) Height = MinHeight = work;
            Content = Frame();
            StateChanged += delegate { ((FrameworkElement)Content).Margin = new Thickness(WindowState == WindowState.Maximized ? 7 : 0); };
            Closing += delegate(object s, System.ComponentModel.CancelEventArgs e) { if (writing) { e.Cancel = true; AskClose(); } };
            Closed += delegate { turn++; Cli.Quiet(); };
        }

        UIElement Frame()
        {
            Grid all = new Grid();
            all.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(252) }); all.ColumnDefinitions.Add(new ColumnDefinition());
            // the rail
            StackPanel head = Ui.Stack(2, new TextBlock { Text = "Qin", FontSize = 40, FontWeight = FontWeights.Bold, Foreground = Brushes.White }, new TextBlock { Text = "צריבת טלפונים", FontSize = 16, Foreground = (Brush)new BrushConverter().ConvertFrom("#B9CBF5") });
            TextBlock foot = new TextBlock { FontSize = 12, Foreground = (Brush)new BrushConverter().ConvertFrom("#8FA6DA"), Text = "גרסת התוכנה " + Ui.En(App.Version) };
            DockPanel side = new DockPanel { Margin = new Thickness(28, 34, 24, 22) };
            DockPanel.SetDock(head, Dock.Top); DockPanel.SetDock(foot, Dock.Bottom); steps.Margin = new Thickness(0, 38, 0, 0); side.Children.Add(head); side.Children.Add(foot); side.Children.Add(steps);
            all.Children.Add(new Border { Background = Ui.B("Rail"), Child = side });
            // the page
            Grid main = new Grid(); Grid.SetColumn(main, 1); all.Children.Add(main);
            main.RowDefinitions.Add(new RowDefinition { Height = new GridLength(38) }); main.RowDefinitions.Add(new RowDefinition()); main.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            StackPanel caption = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right };
            Button less = Ui.Button("\uE921", "Caption", delegate { WindowState = WindowState.Minimized; }, "minimize"); close = Ui.Button("\uE8BB", "Caption", Close, "close");
            less.ToolTip = "מזעור"; close.ToolTip = "סגירה";
            foreach (Button b in new Button[] { less, close }) { WindowChrome.SetIsHitTestVisibleInChrome(b, true); caption.Children.Add(b); }
            main.Children.Add(caption);
            page.Margin = new Thickness(44, 4, 44, 0); Grid.SetRow(page, 1); main.Children.Add(page);
            page.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto }); page.RowDefinitions.Add(new RowDefinition());
            sub.Margin = new Thickness(0, 6, 0, 22);
            page.Children.Add(Ui.Stack(0, title, sub));
            ScrollViewer sc = new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, Content = body, Focusable = false, Padding = new Thickness(0, 0, 0, 8) };
            Grid.SetRow(sc, 1); page.Children.Add(sc);
            DockPanel bar = new DockPanel { Margin = new Thickness(44, 14, 44, 26), LastChildFill = true, MinHeight = 48 };
            DockPanel.SetDock(buttons, Dock.Right); bar.Children.Add(buttons); bar.Children.Add(aside); Grid.SetRow(bar, 2); main.Children.Add(bar);
            Grid.SetColumnSpan(cover, 2); all.Children.Add(cover);
            return all;
        }

        // ---------- pages ----------
        int Show(int step, string head, string under, UIElement inside, UIElement side, params Button[] all)
        {
            At = step; int mine = ++turn;
            title.Text = head; Ui.Fill(sub, under); sub.Visibility = under == "" ? Visibility.Collapsed : Visibility.Visible; title.Margin = new Thickness(0, 0, 0, under == "" ? 20 : 0);
            body.Content = inside; aside.Content = side; buttons.Children.Clear();
            Row(all);
            steps.Children.Clear();
            for (int i = 0; i < rail.Length; i++) steps.Children.Add(Step(i, step));
            cover.Visibility = Visibility.Collapsed; cover.Children.Clear();
            if (!Ui.Still) { page.BeginAnimation(OpacityProperty, new DoubleAnimation(0.2, 1, TimeSpan.FromMilliseconds(220))); }
            return mine;
        }

        // the buttons of the page: the first is the one to press
        // a page that changes by itself takes no key: Enter that was meant for what stood there before would press something else
        void Live(params Button[] all) { Row(false, all); }
        void Row(params Button[] all) { Row(true, all); }
        void Row(bool keys, params Button[] all)
        {
            buttons.Children.Clear();
            for (int i = all.Length - 1; i >= 0; i--) { all[i].Margin = new Thickness(i == all.Length - 1 ? 0 : 12, 0, 0, 0); buttons.Children.Add(all[i]); }
            if (keys && all.Length > 0 && all[0].IsEnabled) { all[0].IsDefault = true; if (IsLoaded) all[0].Focus(); }
        }

        static UIElement Step(int i, int now)
        {
            bool done = i < now, on = i == now; Brush pale = (Brush)new BrushConverter().ConvertFrom("#8FA6DA");
            Grid c = new Grid { Width = 30, Height = 30 };
            c.Children.Add(new Ellipse { Fill = on ? Brushes.White : done ? Ui.B("Good") : Brushes.Transparent, Stroke = on || done ? null : (Brush)new BrushConverter().ConvertFrom("#5B75B4"), StrokeThickness = 1.5 });
            if (done) { TextBlock v = Ui.Icon("\uE73E", 13, "Card"); c.Children.Add(v); }
            else c.Children.Add(new TextBlock { Text = (i + 1).ToString(), FontSize = 14, FontWeight = FontWeights.SemiBold, Foreground = on ? Ui.B("Blue") : pale, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center });
            TextBlock t = new TextBlock { Text = rail[i], FontSize = 16, Foreground = on || done ? Brushes.White : pale, FontWeight = on ? FontWeights.SemiBold : FontWeights.Normal, VerticalAlignment = VerticalAlignment.Center };
            StackPanel p = Ui.Line(13, c, t); p.Margin = new Thickness(0, 0, 0, 20); return p;
        }

        void On(Action a) { Dispatcher.BeginInvoke(a); }

        // work beside the window; what follows it, and what went wrong with it, comes back to the window if the page is still there
        void Work(Action job, Action then, Action<Trouble> wrong)
        {
            int mine = turn;
            Task.Factory.StartNew(delegate
            {
                try { job(); On(delegate { if (mine == turn) then(); }); }
                catch (OperationCanceledException) { }
                catch (Exception e)
                {
                    App.Log(e is Trouble ? "trouble: " + e.Message : "wrong: " + e);
                    if (e.InnerException != null) App.Log("  because: " + e.InnerException.Message);
                    Trouble t = Told(e);
                    On(delegate { if (mine == turn) wrong(t); });
                }
            }, CancellationToken.None, TaskCreationOptions.LongRunning, TaskScheduler.Default);
        }
        static Trouble Told(Exception e)
        {
            Trouble t = e as Trouble; if (t != null) return t;
            if (e is UnauthorizedAccessException) return new Trouble("Windows לא מאפשר לכתוב את הקבצים", "ייתכן שתוכנת האנטי־וירוס חוסמת. מאשרים את התוכנה שם ומנסים שוב.", e);
            return new Trouble("משהו השתבש", "מנסים שוב. אם זה חוזר, שומרים את הדוח ושולחים אותו לתמיכה.", e);
        }
        public void Failed(Exception e) { if (!writing) Wrong(Told(e), Begin); }

        // ---------- 1: the phone and its version ----------
        static string Head { get { return "צריבת " + Kind.Now.Name; } }
        static string Under { get { return "התוכנה מעבירה טלפון " + Kind.Now.Id + " לאנדרואיד 17, ובסוף הוא עולה עם מסך לבחירת הגרסה של הלקוח."; } }

        // which phone: the one that was flashed last is marked
        UIElement Kinds()
        {
            StackPanel tabs = new StackPanel { Orientation = Orientation.Horizontal };
            foreach (Kind k in Kind.All)
            {
                Kind mine = k; RadioButton b = new RadioButton { Content = Ui.En(k.Name), Style = (Style)Ui.Look["Tab"], IsChecked = k == Kind.Now };
                AutomationProperties.SetAutomationId(b, "phone-" + k.Id.ToLowerInvariant());
                b.Checked += delegate { Take(mine); }; tabs.Children.Add(b);
            }
            return new Border { Background = (Brush)new BrushConverter().ConvertFrom("#E3E9F5"), CornerRadius = new CornerRadius(12), Padding = new Thickness(4), Child = tabs, HorizontalAlignment = HorizontalAlignment.Left };
        }
        void Take(Kind k) { if (k != Kind.Now) Take(k, true); }
        void Take(Kind k, bool begin) { Kind.Now = k; Store.Keep("phone", k.Id); if (begin) Begin(); }

        public void Begin()
        {
            here = Store.Here(); only = false;
            Show(PVersion, Head, Under, Ui.Stack(14, Kinds(),
                Ui.Card(Ui.Beside(Ui.Dots("Blue"), Ui.Text("בודק אם יש גרסה חדשה…", 17), 18), "Card", "Line", 26)), Report());
            Values program = null; SystemVersion found = null; Trouble no = null;
            Work(delegate { Pack.FromInstaller(); try { found = Store.Newest(); program = Store.NewProgram(); } catch (Trouble t) { no = t; } }, delegate { newest = found; Versions(program, no); }, delegate(Trouble t) { Versions(null, t); });
        }

        UIElement Kept(SystemVersion v, string more, string icon, string brush, string back)
        {
            string s = "**" + v.Title + "**" + (v.Android != "" ? "  ·  אנדרואיד 17" : "") + (v.Date != "" ? "  ·  " + Ui.En(v.Date) : "");
            return Ui.Card(Ui.Beside(Ui.Circle(icon, 54, brush, back), Ui.Stack(2, Ui.Text(s, 19), Ui.Text(more, 15, "Soft")), 18), "Card", "Line", 22);
        }

        void Versions(Values program, Trouble no)
        {
            UIElement news = null, left = LeftHere();
            if (program != null) news = Ui.Card(Ui.Beside(Ui.Icon("\uE896", 20, "Blue"), Ui.Text("יש גרסה חדשה של תוכנת הצריבה (" + Ui.En(program["version"]) + ").", 15), 14, Ui.Button("עדכון התוכנה", "Link", delegate { NewProgram(program); }, "program")), "BlueSoft", "BlueSoft", 14);
            Button file = Ui.Button("יש לי כבר את הקובץ במחשב", "Link", OwnFile, "own-file"); int own = Pack.All().Count;
            StackPanel links = Ui.Stack(12, Ui.Line(26, file, Ui.Button("אפליקציות לטלפון" + (own > 0 ? " (" + own + ")" : ""), "Link", Apps, "apps")),
                Ui.Line(26, Ui.Button("בדיקה ותיקון של טלפון תקול", "Link", Doctor, "doctor"), Ui.Button("פתיחת בוטלודר בלבד", "Link", UnlockOnly, "unlock")));
            string head = Head, under = Under;
            if (here != null && newest != null && newest.Update > here.Update)
            {
                Show(PVersion, "יש עדכון חדש", "להוריד אותו עכשיו, או להמשיך עם הגרסה שכבר נמצאת במחשב?", Ui.Stack(14, Kinds(), left, news,
                    Kept(newest, "חדש. הורדה של " + App.Size(newest.Size) + ". כשהיא תסתיים, " + here.Title + " יימחק מהמחשב.", "\uE896", "Blue", "BlueSoft"),
                    Kept(here, "נמצא במחשב ומוכן לצריבה.", "\uE73E", "Good", "GoodSoft"), links), Report(),
                    Ui.Button("הורדת העדכון", "Button", delegate { Download(newest); }, "download"), Ui.Button("להמשיך עם " + here.Title, "Second", delegate { Use(here); }, "use-here"));
            }
            else if (here != null)
                Show(PVersion, head, under, Ui.Stack(14, Kinds(), left, news,
                    Kept(here, no != null ? "נמצא במחשב. אין כרגע חיבור לאינטרנט, ולכן לא ידוע אם יש עדכון חדש." : newest == null ? "נמצא במחשב ומוכן לצריבה." : "נמצא במחשב ומוכן לצריבה. זו הגרסה האחרונה.", "\uE73E", "Good", "GoodSoft"), links), Report(),
                    Ui.Button("המשך", "Button", delegate { Use(here); }, "use-here"));
            else if (newest != null)
                Show(PVersion, head, under, Ui.Stack(14, Kinds(), left, news,
                    Kept(newest, "צריך להוריד פעם אחת (" + App.Size(newest.Size) + "). אחר כך צורבים ממנה כמה טלפונים שרוצים, גם בלי אינטרנט.", "\uE896", "Blue", "BlueSoft"), links), Report(),
                    Ui.Button("הורדה", "Button", delegate { Download(newest); }, "download"));
            else
                Show(PVersion, no != null ? no.Title : "אין עדיין גרסה ל־" + Kind.Now.Id, no != null ? no.Help : "אפשר לנסות שוב מאוחר יותר, או לבחור קובץ שכבר נמצא במחשב.", Ui.Stack(14, Kinds(), left, news, links), Report(),
                    Ui.Button("ניסיון נוסף", "Button", Begin, "again"));
        }

        // a bar that fills, with a word above it and one below
        Store.Step Filling(string head, string under, Action stopped)
        {
            TextBlock what = Ui.Text("מתחיל…", 18, "Ink", true), more = Ui.Text(" ", 15, "Soft"); ProgressBar bar = new ProgressBar { Style = (Style)Ui.Look["Bar"], Margin = new Thickness(0, 14, 0, 10) };
            TextBlock number = Ui.Text("0%", 18, "Blue", true);
            int mine = 0;
            mine = Show(PVersion, head, under, Ui.Card(Ui.Stack(0, Ui.Beside(new Grid(), what, 0, number), bar, more), "Card", "Line", 26), Report(), Ui.Button("עצירה", "Second", stopped, "stop"));
            TaskbarItemInfo.ProgressState = TaskbarItemProgressState.Normal;
            DateTime last = DateTime.MinValue;
            return delegate(string w, double part, string m)
            {
                if (mine != turn) return false;
                if ((DateTime.UtcNow - last).TotalMilliseconds < 120 && part < 1) return true;
                last = DateTime.UtcNow;
                On(delegate { if (mine != turn) return; what.Text = w; more.Text = m == "" ? " " : m; bar.Value = part; number.Text = Math.Floor(part * 100) + "%"; TaskbarItemInfo.ProgressValue = part; });
                return true;
            };
        }
        void Calm() { TaskbarItemInfo.ProgressState = TaskbarItemProgressState.None; }

        void Download(SystemVersion v)
        {
            Store.Step p = Filling("מוריד את " + v.Title, "אפשר להמשיך לעבוד במחשב. אם החיבור נקטע, ההורדה ממשיכה מאותו מקום.", delegate { Calm(); Begin(); });
            Work(delegate { Awake(true); try { Store.Fetch(v, p); } finally { Awake(false); } }, delegate { Calm(); here = v; Use(v); }, delegate(Trouble t) { Calm(); Wrong(t, delegate { Download(v); }); });
        }

        void OwnFile()
        {
            Microsoft.Win32.OpenFileDialog d = new Microsoft.Win32.OpenFileDialog { Title = "הקובץ של המערכת", Filter = "קובץ המערכת (*.img.xz;*.img)|*.img.xz;*.img" };
            if (d.ShowDialog(this) == true) OwnFile(d.FileName);
        }
        public void OwnFile(string file)
        {
            Store.Step p = Filling("בודק את הקובץ", "בודק שזה קובץ תקין של המערכת.", delegate { Calm(); Begin(); });
            SystemVersion v = null;
            Work(delegate { v = Store.Own(file, newest, p); }, delegate { Calm(); Use(v); }, delegate(Trouble t) { Calm(); Wrong(t, Begin); });
        }

        void NewProgram(Values v)
        {
            Store.Step p = Filling("מעדכן את תוכנת הצריבה", "התוכנה תיסגר ותיפתח מחדש בעצמה.", delegate { Calm(); Begin(); });
            string setup = System.IO.Path.Combine(App.Folder, "program", "F25-Setup.exe");
            Work(delegate { Net.Get(v["url"], setup, v.Number("size"), v["sha256"].ToLowerInvariant(), delegate(long have, long all, double speed) { return p("מוריד", (double)have / all, App.Size(have) + " מתוך " + App.Size(all)); }); },
                delegate { Calm(); Process.Start(new ProcessStartInfo(setup, "/SILENT /SUPPRESSMSGBOXES /NORESTART /again=1") { UseShellExecute = true }); Close(); }, delegate(Trouble t) { Calm(); Wrong(t, Begin); });
        }

        // Google's tools and its driver: once on every computer
        void Use(SystemVersion v) { use = v; only = v == null; Ready(Connect); }
        void UnlockOnly() { Use(null); }
        void Ready(Action then)
        {
            if (Tools.Ready) { Driver(then); return; }
            Store.Step p = Filling("מכין את המחשב", "פעם אחת בלבד: מוריד מגוגל את הכלים שמדברים עם הטלפון.", delegate { Calm(); Begin(); });
            Work(delegate { Tools.Fetch(p); }, delegate { Calm(); Driver(then); }, delegate(Trouble t) { Calm(); Wrong(t, delegate { Ready(then); }); });
        }
        void Driver(Action then)
        {
            if (Tools.DriverHere) { then(); return; }
            Show(PVersion, "עוד דבר אחד, פעם אחת במחשב הזה", "כדי ש־Windows יכיר את הטלפון בזמן הצריבה צריך את מנהל ההתקן של גוגל.",
                Ui.Card(DriverSteps(), "Card", "Line", 24), Report(),
                Ui.Button("התקנה", "Button", delegate { PutDriver(then); }, "driver"));
        }
        // the second question has "do not install" as its marked button (flasher.yml, windows-asks.png)
        static UIElement DriverSteps()
        {
            return Ui.Stack(16, Ui.Text("אחרי הלחיצה על „התקנה” Windows שואל שתי שאלות:", 17),
                Do(1, "אם לאפשר לתוכנה לבצע שינויים במחשב. **לוחצים „כן”** (Yes)."),
                Do(2, "אם להתקין תוכנת התקן של Google LLC. **לוחצים „התקן”** (Install), ולא על הכפתור המסומן."));
        }
        void PutDriver(Action then)
        {
            bool ok = false;
            Show(At, "מתקין את מנהל ההתקן", "זה לוקח כמה שניות…", Ui.Stack(12, Ui.Card(DriverSteps(), "Card", "Line", 24), Ui.Card(Ui.Beside(Ui.Dots("Blue"), Ui.Text("מחכה לתשובות של Windows. אם לא רואים שאלה, מסתכלים בשורת המשימות למטה.", 16), 18), "BlueSoft", "BlueSoft", 18)), null);
            Work(delegate { ok = Tools.InstallDriver(); }, delegate { if (ok) then(); else Driver(then); }, delegate(Trouble t) { Wrong(t, delegate { PutDriver(then); }); });
        }

        // ---------- what went wrong ----------
        void Wrong(Trouble t, Action again)
        {
            System.Media.SystemSounds.Exclamation.Play();
            Show(At, t.Title, "", Ui.Card(Ui.Beside(Ui.Circle("\uE7BA", 54, "Bad", "BadSoft"), Ui.Text(t.Help, 17), 18), "Card", "Line", 24), Report(), Ui.Button("ניסיון נוסף", "Button", again, "again"), Ui.Button("להתחלה", "Second", Begin, "home"));
        }

        UIElement Report() { return Ui.Button("שמירת דוח", "Link", SaveReport, "report"); }
        void SaveReport()
        {
            Microsoft.Win32.SaveFileDialog d = new Microsoft.Win32.SaveFileDialog { Title = "שמירת דוח", FileName = "F25 דוח " + DateTime.Now.ToString("dd-MM-yyyy HH-mm") + ".txt", Filter = "טקסט|*.txt", InitialDirectory = Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory) };
            if (d.ShowDialog(this) != true) return;
            try { File.Copy(App.LogFile, d.FileName, true); } catch (IOException e) { App.Log(e.Message); } catch (UnauthorizedAccessException e) { App.Log(e.Message); }
        }

        // a question over the page
        void Ask(string head, string text, params Button[] all)
        {
            cover.Children.Clear(); cover.Visibility = Visibility.Visible;
            cover.Children.Add(new Border { Background = new SolidColorBrush(Color.FromArgb(150, 10, 20, 45)) });
            StackPanel b = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 22, 0, 0) };
            foreach (Button x in all) { if (b.Children.Count > 0) x.Margin = new Thickness(12, 0, 0, 0); b.Children.Add(x); }
            Border card = Ui.Card(Ui.Stack(8, Ui.Text(head, 22, "Ink", true), Ui.Text(text, 16, "Soft"), b), "Card", "Line", 30); card.Width = 560; card.VerticalAlignment = VerticalAlignment.Center; card.HorizontalAlignment = HorizontalAlignment.Center;
            cover.Children.Add(card);
        }
        void AskClose()
        {
            Ask("הצריבה עוד לא הסתיימה", "אם סוגרים עכשיו, הטלפון יישאר בלי מערכת עד שצורבים אותו שוב.",
                Ui.Button("להמשיך בצריבה", "Button", delegate { cover.Visibility = Visibility.Collapsed; }, "stay"), Ui.Button("לסגור בכל זאת", "Second", delegate { writing = false; Close(); }, "leave"));
        }

        [DllImport("kernel32.dll")] static extern uint SetThreadExecutionState(uint f);
        // (counts for the thread that asks, as long as it runs)
        static void Awake(bool on) { SetThreadExecutionState(on ? 0x80000001 : 0x80000000); }
    }
}
