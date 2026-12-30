// What an app says about itself: its package, its version and its name, in Hebrew where it has one.
using System;
using System.IO;
using System.IO.Compression;
using System.Text;

namespace F25Flasher
{
    public sealed class Apk
    {
        public string Package = "", Version = "", Title = "";
        public bool Part;                                     // Google splits an app: this is only a part of one
        public bool Music;                                    // it says that it is a player

        static int U(byte[] b, int o) { return b[o] | b[o + 1] << 8; }
        static int I(byte[] b, int o) { return b[o] | b[o + 1] << 8 | b[o + 2] << 16 | b[o + 3] << 24; }

        sealed class Pool
        {
            readonly byte[] b; readonly int at, count, start; readonly bool utf8;
            public Pool(byte[] b, int at) { this.b = b; this.at = at; count = I(b, at + 8); utf8 = (I(b, at + 16) & 0x100) != 0; start = at + I(b, at + 20); }
            public bool Has(string s) { for (int i = 0; i < count; i++) if (this[i] == s) return true; return false; }
            public string this[int i]
            {
                get
                {
                    if (i < 0 || i >= count) return "";
                    int o = start + I(b, at + U(b, at + 2) + i * 4), n;
                    if (utf8)
                    {
                        o += (b[o] & 0x80) != 0 ? 2 : 1; n = b[o++]; if ((n & 0x80) != 0) n = (n & 0x7F) << 8 | b[o++];
                        return Encoding.UTF8.GetString(b, o, n);
                    }
                    n = U(b, o); o += 2; if ((n & 0x8000) != 0) { n = (n & 0x7FFF) << 16 | U(b, o); o += 2; }
                    return Encoding.Unicode.GetString(b, o, n * 2);
                }
            }
        }

        public static Apk Read(byte[] manifest, Func<byte[]> resources)
        {
            try
            {
                Apk r = new Apk(); Pool words = null; int ids = 0, known = 0, label = 0; byte[] b = manifest;
                for (int o = U(b, 2); o + 8 <= b.Length; )
                {
                    int type = U(b, o), head = U(b, o + 2), size = I(b, o + 4);
                    if (size < 8) break;
                    if (type == 1) words = new Pool(b, o);
                    else if (type == 0x180) { ids = o + head; known = (size - head) / 4; }
                    else if (type == 0x102 && words != null)
                    {
                        string tag = words[I(b, o + head + 4)];
                        if (tag != "manifest" && tag != "application") { o += size; continue; }
                        int a = o + head + U(b, o + head + 8), each = U(b, o + head + 10), n = U(b, o + head + 12);
                        for (int i = 0; i < n; i++, a += each)
                        {
                            int name = I(b, a + 4), id = name < known ? I(b, ids + name * 4) : 0, kind = b[a + 15], data = I(b, a + 16);
                            string text = kind == 3 ? words[data] : "", said = words[name];
                            if (tag == "manifest" && said == "package") r.Package = text;
                            else if (tag == "manifest" && said == "split") r.Part = true;
                            else if (tag == "manifest" && id == 0x0101021C) r.Version = text;
                            else if (tag == "application" && id == 0x01010001) { r.Title = text; if (kind == 1) label = data; }
                        }
                        if (tag == "application") break;
                    }
                    o += size;
                }
                r.Music = words != null && (words.Has("android.intent.category.APP_MUSIC") || words.Has("android.intent.action.MUSIC_PLAYER"));
                if (label != 0) { byte[] all = resources(); if (all != null && all.Length > 12) r.Title = Text(all, label, 0) ?? ""; }
                if (r.Title.Trim() == "") r.Title = r.Package;
                r.Title = r.Title.Trim(); return r;
            }
            catch (IndexOutOfRangeException e) { throw Bad(e); } catch (ArgumentException e) { throw Bad(e); }
        }

        // the text behind a number: Hebrew, or what the app has for every language
        static string Text(byte[] b, int id, int deep)
        {
            Pool words = null; string best = null; int rank = -1;
            for (int o = U(b, 2); o + 8 <= b.Length; )
            {
                int type = U(b, o), head = U(b, o + 2), size = I(b, o + 4);
                if (size < 8) break;
                if (type == 1) words = new Pool(b, o);
                else if (type == 0x200 && I(b, o + 8) == (int)((uint)id >> 24))
                    for (int q = o + head; q + 8 <= o + size; )
                    {
                        int t = U(b, q), h = U(b, q + 2), s = I(b, q + 4);
                        if (s < 8) break;
                        if (t == 0x201 && b[q + 8] == (id >> 16 & 0xFF))
                        {
                            string lang = Encoding.ASCII.GetString(b, q + 28, 2); int mine = lang == "iw" || lang == "he" ? 2 : lang == "\0\0" ? 1 : 0, at = Entry(b, q, h, id & 0xFFFF);
                            if (mine > rank && at >= 0)
                            {
                                int e = q + I(b, q + 16) + at, flags = U(b, e + 2), kind, data;
                                if ((flags & 1) == 0)
                                {
                                    if ((flags & 8) != 0) { kind = flags >> 8; data = I(b, e + 4); } else { int v = e + U(b, e); kind = b[v + 3]; data = I(b, v + 4); }
                                    string x = kind == 3 && words != null ? words[data] : kind == 1 && deep < 4 ? Text(b, data, deep + 1) : null;
                                    if (!string.IsNullOrEmpty(x)) { best = x; rank = mine; }
                                }
                            }
                        }
                        q += s;
                    }
                o += size;
            }
            return best;
        }
        static int Entry(byte[] b, int q, int head, int entry)
        {
            int flags = b[q + 9], count = I(b, q + 12), v;
            if ((flags & 1) != 0) { for (int i = 0; i < count; i++) if (U(b, q + head + i * 4) == entry) return U(b, q + head + i * 4 + 2) * 4; return -1; }
            if (entry >= count) return -1;
            if ((flags & 2) != 0) { v = U(b, q + head + entry * 2); return v == 0xFFFF ? -1 : v * 4; }
            return I(b, q + head + entry * 4);
        }

        static Trouble Bad(Exception e) { return new Trouble("זה לא קובץ של אפליקציה", "בוחרים קובץ שהשם שלו נגמר ב־" + Ui.En(".apk") + ".", e); }

        public static Apk Read(string file)
        {
            try
            {
                using (ZipArchive z = ZipFile.OpenRead(file))
                {
                    byte[] m = Piece(z, "AndroidManifest.xml");
                    if (m == null) throw Bad(null);
                    Apk r = Read(m, delegate { return Piece(z, "resources.arsc"); });
                    if (r.Package == "") throw Bad(null);
                    return r;
                }
            }
            catch (InvalidDataException e) { throw Bad(e); }
        }
        static byte[] Piece(ZipArchive z, string name)
        {
            ZipArchiveEntry e = z.GetEntry(name); if (e == null) return null;
            using (Stream s = e.Open()) using (MemoryStream m = new MemoryStream()) { s.CopyTo(m); return m.ToArray(); }
        }
    }
}
