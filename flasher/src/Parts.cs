// The pieces every page is made of.
using System;
using System.IO;
using System.Reflection;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using Path = System.Windows.Shapes.Path;

namespace F25Flasher
{
    public static class Ui
    {
        public static readonly ResourceDictionary Look = Read();
        static ResourceDictionary Read() { using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream("Look.xaml")) return (ResourceDictionary)XamlReader.Load(s); }
        public static Brush B(string name) { return (Brush)Look[name]; }
        public static bool Still;                             // pictures for the tests: nothing moves

        // English and signs inside Hebrew stay in their order
        public static string En(string s) { return "\u200E" + s + "\u200E"; }

        public static TextBlock Text(string s, double size, string brush = "Ink", bool bold = false)
        {
            TextBlock t = new TextBlock { FontSize = size, Foreground = B(brush), TextWrapping = TextWrapping.Wrap, FontWeight = bold ? FontWeights.SemiBold : FontWeights.Normal, LineHeight = Math.Round(size * 1.42), LineStackingStrategy = LineStackingStrategy.BlockLineHeight };
            Fill(t, s); return t;
        }
        // **bold** inside a text
        public static void Fill(TextBlock t, string s)
        {
            t.Inlines.Clear(); string[] p = s.Split(new string[] { "**" }, StringSplitOptions.None);
            for (int i = 0; i < p.Length; i++) if (p[i] != "") t.Inlines.Add(new Run(p[i]) { FontWeight = i % 2 == 1 ? FontWeights.SemiBold : t.FontWeight });
        }

        public static TextBlock Icon(string code, double size, string brush)
        {
            return new TextBlock { Text = code, FontFamily = new FontFamily("Segoe MDL2 Assets"), FontSize = size, Foreground = B(brush), HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center, FlowDirection = FlowDirection.LeftToRight };
        }

        public static Border Card(UIElement inside, string back = "Card", string line = "Line", double pad = 20)
        {
            return new Border { Background = B(back), BorderBrush = B(line), BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(14), Padding = new Thickness(pad), VerticalAlignment = VerticalAlignment.Top, Child = inside };
        }

        public static Button Button(string text, string style, Action pressed, string id)
        {
            Button b = new Button { Content = text, Style = (Style)Look[style] };
            b.Click += delegate { App.Log("pressed: " + id); pressed(); };
            AutomationProperties.SetAutomationId(b, id);
            return b;
        }

        public static StackPanel Stack(double gap, params UIElement[] all)
        {
            StackPanel p = new StackPanel(); bool first = true;
            foreach (UIElement e in all)
            {
                if (e == null) continue;
                FrameworkElement f = e as FrameworkElement;
                if (!first && f != null) f.Margin = new Thickness(f.Margin.Left, f.Margin.Top + gap, f.Margin.Right, f.Margin.Bottom);
                p.Children.Add(e); first = false;
            }
            return p;
        }
        // things beside each other, from the right
        public static StackPanel Line(double gap, params UIElement[] all)
        {
            StackPanel p = Stack(0, all); p.Orientation = Orientation.Horizontal; bool first = true;
            foreach (UIElement e in p.Children) { FrameworkElement f = (FrameworkElement)e; f.VerticalAlignment = VerticalAlignment.Center; if (!first) f.Margin = new Thickness(gap, 0, 0, 0); first = false; }
            return p;
        }
        // an icon, and beside it a text that takes the rest of the line
        public static DockPanel Beside(FrameworkElement start, FrameworkElement rest, double gap, FrameworkElement end = null)
        {
            DockPanel d = new DockPanel { LastChildFill = true };
            DockPanel.SetDock(start, Dock.Left); d.Children.Add(start);         // "left" is where a line starts: the right side here
            if (end != null) { DockPanel.SetDock(end, Dock.Right); end.VerticalAlignment = VerticalAlignment.Center; end.Margin = new Thickness(gap, 0, 0, 0); d.Children.Add(end); }
            rest.Margin = new Thickness(gap, 0, 0, 0); rest.VerticalAlignment = VerticalAlignment.Center; d.Children.Add(rest);
            return d;
        }

        public static Grid Circle(string icon, double size, string brush, string back)
        {
            Grid g = new Grid { Width = size, Height = size, VerticalAlignment = VerticalAlignment.Center };
            g.Children.Add(new Ellipse { Fill = B(back) }); g.Children.Add(Icon(icon, size * 0.46, brush));
            return g;
        }
        public static Grid Number(int n, double size, string brush, string back)
        {
            Grid g = new Grid { Width = size, Height = size, VerticalAlignment = VerticalAlignment.Top };
            g.Children.Add(new Ellipse { Fill = B(back) });
            g.Children.Add(new TextBlock { Text = n.ToString(), FontSize = size * 0.5, FontWeight = FontWeights.Bold, Foreground = B(brush), HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center });
            return g;
        }

        // three dots that take turns: something is going on
        public static StackPanel Dots(string brush)
        {
            StackPanel p = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            for (int i = 0; i < 3; i++)
            {
                Ellipse e = new Ellipse { Width = 9, Height = 9, Fill = B(brush), Margin = new Thickness(i == 0 ? 0 : 6, 0, 0, 0), Opacity = Still ? 1 - i * 0.3 : 0.25 };
                if (!Still) e.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0.25, 1, TimeSpan.FromMilliseconds(450)) { AutoReverse = true, RepeatBehavior = RepeatBehavior.Forever, BeginTime = TimeSpan.FromMilliseconds(i * 220) });
                p.Children.Add(e);
            }
            return p;
        }

        public static void Pulse(UIElement e)
        {
            if (!Still) e.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(1, 0.45, TimeSpan.FromMilliseconds(650)) { AutoReverse = true, RepeatBehavior = RepeatBehavior.Forever });
        }
    }

    // How much is done, as a ring
    public sealed class Ring : Grid
    {
        readonly Path arc = new Path { StrokeThickness = 14, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round };
        readonly TextBlock number = new TextBlock { FontWeight = FontWeights.Bold, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center, FlowDirection = FlowDirection.LeftToRight };
        double now;
        public Ring(double size)
        {
            Width = Height = size; FlowDirection = FlowDirection.LeftToRight;
            Children.Add(new Ellipse { Stroke = (Brush)new BrushConverter().ConvertFrom("#DFE7F6"), StrokeThickness = 14 });
            arc.Stroke = Ui.B("Blue"); Children.Add(arc);
            number.FontSize = size * 0.23; number.Foreground = Ui.B("Ink"); Children.Add(number);
            Value = 0;
        }
        public double Value
        {
            get { return now; }
            set
            {
                now = Math.Max(0, Math.Min(1, value)); number.Text = Math.Floor(now * 100 + 0.0001) + "%";
                double r = Width / 2 - 7, c = Width / 2, a = Math.Min(0.9999, now) * 2 * Math.PI;
                if (now <= 0.001) { arc.Data = null; return; }
                PathFigure f = new PathFigure { StartPoint = new Point(c, c - r) };
                f.Segments.Add(new ArcSegment(new Point(c + r * Math.Sin(a), c - r * Math.Cos(a)), new Size(r, r), 0, a > Math.PI, SweepDirection.Clockwise, true));
                arc.Data = new PathGeometry(new PathFigure[] { f });
            }
        }
    }
}
