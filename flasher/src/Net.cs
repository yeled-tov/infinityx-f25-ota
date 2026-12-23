// Downloads: goes on after a cut from where it stopped, and trusts nothing before its SHA-256 is right.
using System;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Text;
using System.Threading;

namespace F25Flasher
{
    public delegate bool Progress(long have, long all, double perSecond);     // false: stop

    public static class Net
    {
        static Net()
        {
            // the default of old settings is TLS 1.0, which the servers refuse
            ServicePointManager.SecurityProtocol = (SecurityProtocolType)(3072 | 768 | 12288);
            ServicePointManager.DefaultConnectionLimit = 8;
        }
        public static int Pause = 3000;                       // between tries

        public static bool Local(string url) { return url.StartsWith("http://127.0.0.1:"); }      // the tests

        static HttpWebRequest Ask(string url)
        {
            HttpWebRequest r;
            try { r = (HttpWebRequest)WebRequest.Create(url); }
            catch (NotSupportedException) { throw new Trouble("הכתובת להורדה לא תקינה", "כדאי לעדכן את התוכנה."); }
            r.UserAgent = "F25Flasher"; r.Timeout = 30000; r.ReadWriteTimeout = 45000; r.AllowAutoRedirect = true;
            r.CachePolicy = new System.Net.Cache.RequestCachePolicy(System.Net.Cache.RequestCacheLevel.NoCacheNoStore);
            if (r.Proxy != null) r.Proxy.Credentials = CredentialCache.DefaultCredentials;
            return r;
        }

        // a small text, or null when the server has none
        public static string Text(string url)
        {
            for (int i = 0; ; i++)
            {
                try
                {
                    using (HttpWebResponse a = (HttpWebResponse)Ask(url).GetResponse())
                    using (StreamReader s = new StreamReader(a.GetResponseStream(), Encoding.UTF8))
                    {
                        char[] b = new char[1 << 18]; int n = s.ReadBlock(b, 0, b.Length);
                        return new string(b, 0, n);
                    }
                }
                catch (WebException e)
                {
                    HttpWebResponse a = e.Response as HttpWebResponse;
                    if (a != null && a.StatusCode == HttpStatusCode.NotFound) return null;
                    App.Log(url + ": " + Why(e));
                    if (i >= 2) throw NoNet(e);
                    Thread.Sleep(Pause);
                }
                catch (IOException e) { App.Log(url + ": " + e.Message); if (i >= 2) throw NoNet(e); Thread.Sleep(Pause); }
            }
        }

        static string Why(WebException e)
        {
            HttpWebResponse a = e.Response as HttpWebResponse;
            return e.Status + (a != null ? " " + (int)a.StatusCode : "") + " " + e.Message;
        }

        static Trouble NoNet(Exception e)
        {
            WebException w = e as WebException; HttpWebResponse a = w == null ? null : w.Response as HttpWebResponse;
            if (w != null && (w.Status == WebExceptionStatus.TrustFailure || w.Status == WebExceptionStatus.SecureChannelFailure))
                return new Trouble("החיבור לאתר ההורדות לא אושר", "בודקים שהתאריך והשעה במחשב נכונים. אם יש במחשב סינון אינטרנט, צריך לבקש ממנו לפתוח את github.com ואת dl.google.com.", e);
            if (a != null && ((int)a.StatusCode == 403 || (int)a.StatusCode == 418 || (int)a.StatusCode == 451))
                return new Trouble("ההורדה נחסמה", "כנראה סינון האינטרנט במחשב חוסם את אתר ההורדות. צריך לבקש ממנו לפתוח את github.com ואת dl.google.com, או לבחור קובץ שכבר נמצא במחשב.", e);
            return new Trouble("אין חיבור לאינטרנט", "בודקים שהמחשב מחובר לאינטרנט ומנסים שוב. מה שכבר ירד נשמר, וההורדה תמשיך מאותו מקום.", e);
        }

        // url -> file, exactly size bytes with this SHA-256
        public static void Get(string url, string file, long size, string sha, Progress p)
        {
            string part = file + ".part";
            Directory.CreateDirectory(Path.GetDirectoryName(file));
            if (File.Exists(file) && new FileInfo(file).Length == size && App.Hash(file, delegate(long at) { return p(at, size, 0); }) == sha) return;
            App.Remove(file);
            for (int again = 0; ; again++)
            {
                Fetch(url, part, size, p);
                if (App.Hash(part, delegate(long at) { return p(size, size, 0); }) == sha) break;
                App.Log("bad SHA-256: " + url); App.Remove(part);
                if (again > 0) throw new Trouble("הקובץ שירד לא תקין", "ההורדה הגיעה פגומה פעמיים, ולכן הקובץ נמחק ושום דבר לא נצרב. מנסים שוב מאוחר יותר או מרשת אחרת.");
            }
            File.Move(part, file);
        }

        static void Fetch(string url, string part, long size, Progress p)
        {
            int failed = 0; byte[] b = new byte[1 << 17];
            while (true)
            {
                long have = File.Exists(part) ? new FileInfo(part).Length : 0;
                if (have > size) { App.Remove(part); have = 0; }
                if (have == size) return;
                long before = have;
                try
                {
                    HttpWebRequest r = Ask(url);
                    if (have > 0) r.AddRange(have);
                    using (HttpWebResponse a = (HttpWebResponse)r.GetResponse())
                    {
                        if (have > 0 && a.StatusCode != HttpStatusCode.PartialContent) have = before = 0;      // the server starts from the beginning
                        if (a.ContentLength > 0 && have + a.ContentLength != size) throw new Trouble("הקובץ באתר השתנה", "סוגרים את התוכנה, פותחים אותה שוב ומורידים מחדש.");
                        using (Stream s = a.GetResponseStream())
                        using (FileStream f = new FileStream(part, have > 0 ? FileMode.Append : FileMode.Create, FileAccess.Write, FileShare.Read, 1 << 20))
                        {
                            Stopwatch w = Stopwatch.StartNew(); long from = have, mark = have; double speed = 0; double last = 0; int n;
                            while ((n = s.Read(b, 0, b.Length)) > 0)
                            {
                                f.Write(b, 0, n); have += n;
                                double t = w.Elapsed.TotalSeconds;
                                if (t - last >= 0.5)
                                {
                                    double now = (have - mark) / (t - last); speed = speed == 0 ? now : speed * 0.85 + now * 0.15; mark = have; last = t;
                                    if (!p(have, size, speed)) throw new OperationCanceledException();
                                }
                                if (have > size) break;
                            }
                        }
                    }
                }
                catch (WebException e) { App.Log(url + ": " + Why(e)); if (++failed > 5) throw NoNet(e); }
                catch (IOException e)
                {
                    App.Log(url + ": " + e.Message);
                    if (Full(e)) throw new Trouble("אין מקום פנוי בכונן", "מפנים מקום במחשב ומנסים שוב. מה שכבר ירד נשמר.", e);
                    if (++failed > 5) throw NoNet(e);
                }
                if (have > before) failed = Math.Min(failed, 1);           // it goes on, slowly
                if (have >= size) continue;
                for (int i = 0; i < Pause / 100; i++) { if (!p(have, size, 0)) throw new OperationCanceledException(); Thread.Sleep(100); }
            }
        }

        public static bool Full(IOException e) { int c = e.HResult & 0xFFFF; return c == 112 || c == 39; }
    }
}
