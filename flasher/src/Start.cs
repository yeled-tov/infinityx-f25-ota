// Into fastboot without any keys. Every start of these phones begins with about three seconds in which the first program of
// the chip listens on the cable, as a serial port. It takes one word there, the maker's own, and then the phone goes to
// fastboot instead of Android. It answers with the same word from its end. Nothing is written to the phone by this.
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using Microsoft.Win32;
using Microsoft.Win32.SafeHandles;

namespace F25Flasher
{
    public static class FirstSeconds
    {
        const string Word = "FASTBOOT", Back = "TOOBTSAF";
        static long answered;                                 // when a phone took the word (UTC ticks)

        // a phone that took the word a moment ago is on its way to fastboot
        public static bool JustAnswered { get { return DateTime.UtcNow.Ticks - Interlocked.Read(ref answered) < TimeSpan.FromSeconds(25).Ticks; } }

        // how many times a phone began to start in the last minutes. One that begins again and again never gets further
        static readonly List<long> began = new List<long>();
        public static int Began(TimeSpan time) { long from = DateTime.UtcNow.Ticks - time.Ticks; lock (began) return began.FindAll(delegate(long t) { return t > from; }).Count; }
        public static void Forget() { lock (began) began.Clear(); }

        // listens whenever now() says so, until go() says it is over
        public static void Listen(Func<bool> go) { Listen(go, go); }
        public static void Listen(Func<bool> now, Func<bool> go)
        {
            Thread t = new Thread(delegate()
            {
                try
                {
                    bool there = false;
                    while (go())
                    {
                        string port = Port();
                        if (port != null && !there) lock (began) began.Add(DateTime.UtcNow.Ticks);
                        there = port != null;
                        if (port != null && now())
                        {
                            bool ok = Ask(port); App.Log("a phone starts (" + port + "): " + (ok ? "it goes to fastboot" : "no answer"));
                            if (ok) { Interlocked.Exchange(ref answered, DateTime.UtcNow.Ticks); while (Port() != null && go()) Thread.Sleep(100); }
                        }
                        Thread.Sleep(60);
                    }
                }
                catch (Exception e) { App.Log("listening for a start: " + e); }      // without it there are still the keys
            }) { IsBackground = true, Priority = ThreadPriority.AboveNormal };
            t.Start();
        }

        // The serial port of a phone that starts right now, or null. Read where Windows keeps its live list: it must be quick
        static string Port()
        {
            if (Tools.Fixed != null) return System.IO.File.Exists(System.IO.Path.Combine(Tools.Fixed, "starts.txt")) ? "test" : null;
            List<string> live = new List<string>();
            using (RegistryKey k = Registry.LocalMachine.OpenSubKey(@"HARDWARE\DEVICEMAP\SERIALCOMM"))
            {
                if (k == null) return null;
                foreach (string n in k.GetValueNames()) live.Add(k.GetValue(n) as string);
            }
            if (live.Count == 0) return null;
            using (RegistryKey k = Registry.LocalMachine.OpenSubKey(@"SYSTEM\CurrentControlSet\Enum\USB\VID_0E8D&PID_2000"))
            {
                if (k == null) return null;
                foreach (string n in k.GetSubKeyNames())
                    using (RegistryKey p = k.OpenSubKey(n + @"\Device Parameters"))
                    {
                        string name = p == null ? null : p.GetValue("PortName") as string;
                        if (name != null && live.Contains(name)) return name;
                    }
            }
            return null;
        }

        static bool Ask(string port)
        {
            if (Tools.Fixed != null) { System.IO.File.Delete(System.IO.Path.Combine(Tools.Fixed, "starts.txt")); return true; }
            DateTime end = DateTime.UtcNow.AddSeconds(6); SafeFileHandle h = null;
            try
            {
                while (true)
                {
                    h = CreateFile(@"\\.\" + port, 0xC0000000, 0, IntPtr.Zero, 3, 0, IntPtr.Zero);
                    if (!h.IsInvalid) break;
                    int wrong = Marshal.GetLastWin32Error(); h.Dispose();
                    if (Port() != port || DateTime.UtcNow > end) { App.Log(port + " does not open: " + wrong); return false; }
                    Thread.Sleep(30);
                }
                Dcb d = new Dcb { Length = 28 };
                if (GetCommState(h, ref d)) { d.Baud = 115200; d.Size = 8; d.Parity = 0; d.Stop = 0; d.Flags = 0x1011; SetCommState(h, ref d); }      // binary, DTR and RTS on
                Waits w = new Waits { ReadAll = 50, WriteAll = 500 }; SetCommTimeouts(h, ref w);
                byte[] say = Encoding.ASCII.GetBytes(Word), b = new byte[64]; string heard = ""; uint n;
                while (DateTime.UtcNow < end)
                {
                    if (!WriteFile(h, say, (uint)say.Length, out n, IntPtr.Zero) || !ReadFile(h, b, (uint)b.Length, out n, IntPtr.Zero)) return false;      // it is gone
                    heard += Encoding.ASCII.GetString(b, 0, (int)n);
                    if (heard.Contains(Back)) { Thread.Sleep(300); return true; }
                }
                return false;
            }
            finally { if (h != null) h.Dispose(); }
        }

        [StructLayout(LayoutKind.Sequential)] struct Dcb { public uint Length, Baud, Flags; public ushort R, XonLimit, XoffLimit; public byte Size, Parity, Stop, Xon, Xoff, Error, Eof, Event; public ushort R1; }
        [StructLayout(LayoutKind.Sequential)] struct Waits { public uint ReadGap, ReadEach, ReadAll, WriteEach, WriteAll; }
        [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)] static extern SafeFileHandle CreateFile(string name, uint access, uint share, IntPtr security, uint how, uint flags, IntPtr template);
        [DllImport("kernel32.dll", SetLastError = true)] static extern bool ReadFile(SafeFileHandle h, byte[] b, uint n, out uint done, IntPtr o);
        [DllImport("kernel32.dll", SetLastError = true)] static extern bool WriteFile(SafeFileHandle h, byte[] b, uint n, out uint done, IntPtr o);
        [DllImport("kernel32.dll", SetLastError = true)] static extern bool GetCommState(SafeFileHandle h, ref Dcb d);
        [DllImport("kernel32.dll", SetLastError = true)] static extern bool SetCommState(SafeFileHandle h, ref Dcb d);
        [DllImport("kernel32.dll", SetLastError = true)] static extern bool SetCommTimeouts(SafeFileHandle h, ref Waits w);
    }
}
