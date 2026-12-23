using System;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows;

namespace F25Flasher
{
    static class Start
    {
        [DllImport("user32.dll")] static extern bool SetForegroundWindow(IntPtr window);
        [DllImport("user32.dll")] static extern bool ShowWindow(IntPtr window, int how);

        // after an update the one before is just closing
        static bool Free(Mutex one) { try { return one.WaitOne(3000); } catch (AbandonedMutexException) { return true; } }

        // it is open already: that window comes to the front
        static void Forward()
        {
            using (Process me = Process.GetCurrentProcess())
                foreach (Process p in Process.GetProcessesByName(me.ProcessName))
                    using (p) if (p.Id != me.Id && p.SessionId == me.SessionId && p.MainWindowHandle != IntPtr.Zero) { ShowWindow(p.MainWindowHandle, 9); SetForegroundWindow(p.MainWindowHandle); }
        }

        [STAThread]
        static int Main(string[] args)
        {
            bool mine;
            using (Mutex one = new Mutex(true, "F25Flasher.one", out mine))
            {
                if (!mine && !Free(one)) { Forward(); return 0; }
                try { Store.Open(); App.StartLog(); }
                catch (Exception e)
                {
                    if (!(e is IOException) && !(e is UnauthorizedAccessException)) throw;
                    MessageBox.Show("אי אפשר לכתוב לתיקייה של התוכנה:\n" + e.Message, App.Name, MessageBoxButton.OK, MessageBoxImage.Error, MessageBoxResult.OK, MessageBoxOptions.RightAlign | MessageBoxOptions.RtlReading);
                    return 1;
                }
                AppDomain.CurrentDomain.UnhandledException += delegate(object s, UnhandledExceptionEventArgs e) { App.Log("crash: " + e.ExceptionObject); };
                Application a = new Application { ShutdownMode = ShutdownMode.OnMainWindowClose };
                MainWindow w = new MainWindow();
                a.DispatcherUnhandledException += delegate(object s, System.Windows.Threading.DispatcherUnhandledExceptionEventArgs e) { App.Log("crash: " + e.Exception); e.Handled = true; w.Failed(e.Exception); };
                w.Begin();
                a.Run(w);
                Cli.Quiet();
                return 0;
            }
        }
    }
}
