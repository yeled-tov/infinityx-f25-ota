// Reads .xz files (LZMA2 only, as "xz" writes them). C# 5, so that the compiler every Windows has can build it.
using System;
using System.Collections.Generic;
using System.IO;
using System.Threading.Tasks;

namespace F25Flasher
{
    public sealed class XzReader : Stream
    {
        readonly Stream src;
        readonly byte[] inBuf = new byte[1 << 16];          // the largest chunk of LZMA2 is 64 KB
        byte[] raw = new byte[1 << 20];
        int rawPos, rawLen;
        long srcPos;                                          // bytes read from src
        long unpacked;                                        // bytes given out
        byte[] dict; int dictPos; bool dictFull; int outFrom; // what is between outFrom and dictPos was not given out yet
        int checkSize, kind; bool ended, inBlock; long blockStart;
        // LZMA
        const int ProbInit = 1024;
        readonly ushort[] lit = new ushort[0x300 << 4];
        readonly ushort[] isMatch = new ushort[12 << 4], isRep = new ushort[12], isRepG0 = new ushort[12], isRepG1 = new ushort[12], isRepG2 = new ushort[12], isRep0Long = new ushort[12 << 4];
        readonly ushort[] posSlot = new ushort[4 << 6], posSpec = new ushort[115], align = new ushort[16];
        readonly Len lenDec = new Len(), repLen = new Len();
        int lc, lp, pb, state; uint rep0, rep1, rep2, rep3;
        uint range, code; byte[] rc = new byte[1 << 16]; int rcPos;
        bool needDict = true, needProps = true;

        sealed class Len
        {
            public ushort choice, choice2; public readonly ushort[] low = new ushort[16 << 3], mid = new ushort[16 << 3], high = new ushort[256];
            public void Reset() { choice = choice2 = ProbInit; Fill(low); Fill(mid); Fill(high); }
        }

        static void Fill(ushort[] a) { for (int i = 0; i < a.Length; i++) a[i] = ProbInit; }

        public XzReader(Stream s)
        {
            src = s;
            byte[] h = Need(12);
            if (h[0] != 0xFD || h[1] != '7' || h[2] != 'z' || h[3] != 'X' || h[4] != 'Z' || h[5] != 0) throw new InvalidDataException("not an xz file");
            kind = h[7] & 15;
            checkSize = kind == 0 ? 0 : 4 << ((kind - 1) / 3);
        }

        // one block that is in memory: what follows its header
        XzReader(byte[] block, uint dictSize)
        {
            src = Stream.Null; raw = block; rawLen = block.Length; alone = true;
            Begin(dictSize);
        }
        readonly bool alone;

        // Unpacks the whole file. The blocks do not need each other, so all processors work.
        // give: gets the data in order; done: gets how much of the file was read, and says whether to go on
        public static void Unpack(string file, Action<byte[], int> give, Func<long, bool> done)
        {
            int workers = Math.Max(1, Math.Min(Environment.ProcessorCount, 8));
            if (IntPtr.Size == 4) workers = Math.Min(workers, 2);
            using (FileStream f = new FileStream(file, FileMode.Open, FileAccess.Read, FileShare.Read, 1 << 20))
            {
                XzReader x = new XzReader(f);
                Queue<KeyValuePair<Task<byte[]>, long>> work = new Queue<KeyValuePair<Task<byte[]>, long>>();
                try
                {
                    bool more = true;
                    while (more || work.Count > 0)
                    {
                        while (more && work.Count < workers + 1)
                        {
                            more = x.NextBlock();
                            if (!more) break;
                            if (x.packedSize <= 0 || x.fullSize <= 0 || x.packedSize > 1 << 28 || x.fullSize > 1 << 28)
                            {
                                if (work.Count > 0) throw new InvalidDataException("a block without its size");
                                byte[] b = new byte[1 << 20]; int n;      // written by one thread: as a stream
                                x.Begin(x.dictSize);
                                while ((n = x.Read(b, 0, b.Length)) > 0) { give(b, n); if (!done(x.srcPos)) throw new OperationCanceledException(); }
                                return;
                            }
                            byte[] packed = x.Need((int)x.packedSize);
                            while ((x.srcPos - x.blockStart) % 4 != 0) x.ReadRaw();
                            byte[] check = x.Need(x.checkSize); x.inBlock = false; int kind = x.kind;
                            uint dictSize = x.dictSize; int size = (int)x.fullSize;
                            work.Enqueue(new KeyValuePair<Task<byte[]>, long>(Task.Factory.StartNew(delegate { return Block(packed, dictSize, size, kind, check); }), x.srcPos));
                        }
                        if (work.Count == 0) break;
                        KeyValuePair<Task<byte[]>, long> w = work.Dequeue();
                        byte[] full;
                        try { full = w.Key.Result; } catch (AggregateException e) { throw new InvalidDataException(e.InnerException.Message, e.InnerException); }
                        give(full, full.Length);
                        if (!done(w.Value)) throw new OperationCanceledException();
                    }
                }
                finally { foreach (KeyValuePair<Task<byte[]>, long> w in work) try { w.Key.Wait(); } catch (AggregateException) { } }
            }
        }

        static byte[] Block(byte[] packed, uint dictSize, int size, int kind, byte[] check)
        {
            XzReader x = new XzReader(packed, dictSize);
            byte[] b = new byte[size]; int at = 0, n;
            while (at < size && (n = x.Read(b, at, size - at)) > 0) at += n;
            if (at != size) throw new InvalidDataException("a block is too short");
            byte[] got = kind == 1 ? BitConverter.GetBytes(~(uint)Crc(crc32, 0xFFFFFFFF, b)) : kind == 4 ? BitConverter.GetBytes(~Crc(crc64, ulong.MaxValue, b)) : null;
            if (kind == 10) using (System.Security.Cryptography.SHA256 h = System.Security.Cryptography.SHA256.Create()) got = h.ComputeHash(b);
            for (int i = 0; got != null && i < check.Length; i++) if (got[i] != check[i]) throw new InvalidDataException("a block is damaged");
            return b;
        }

        static readonly ulong[] crc32 = Table(0xEDB88320), crc64 = Table(0xC96C5795D7870F42);
        static ulong[] Table(ulong poly)
        {
            ulong[] t = new ulong[256];
            for (uint i = 0; i < 256; i++) { ulong r = i; for (int k = 0; k < 8; k++) r = (r & 1) != 0 ? r >> 1 ^ poly : r >> 1; t[i] = r; }
            return t;
        }
        static ulong Crc(ulong[] t, ulong c, byte[] b) { for (int i = 0; i < b.Length; i++) c = t[(byte)c ^ b[i]] ^ c >> 8; return c; }

        byte ReadRaw()
        {
            if (rawPos == rawLen)
            {
                rawLen = src.Read(raw, 0, raw.Length); rawPos = 0;
                if (rawLen <= 0) { rawLen = 0; throw new EndOfStreamException("the file ends too early"); }
            }
            srcPos++;
            return raw[rawPos++];
        }

        void ReadRaw(byte[] b, int n)
        {
            int at = 0;
            while (at < n)
            {
                if (rawPos == rawLen) { b[at++] = ReadRaw(); continue; }
                int c = Math.Min(n - at, rawLen - rawPos);
                Buffer.BlockCopy(raw, rawPos, b, at, c); rawPos += c; at += c; srcPos += c;
            }
        }

        byte[] Need(int n) { byte[] b = new byte[n]; ReadRaw(b, n); return b; }

        long VarInt()
        {
            long v = 0; int shift = 0; byte b;
            do { b = ReadRaw(); v |= (long)(b & 0x7F) << shift; shift += 7; } while ((b & 0x80) != 0 && shift < 63);
            return v;
        }

        // one more block, or the end of the file
        bool NextBlock()
        {
            blockStart = srcPos;
            int size = ReadRaw();
            if (size == 0) { ended = true; return false; }     // the index: nothing in it is needed
            int left = (size + 1) * 4 - 1;
            long start = srcPos;
            int flags = ReadRaw();
            if ((flags & 0x3C) != 0 || (flags & 3) != 0) throw new InvalidDataException("unknown filters");
            packedSize = (flags & 0x40) != 0 ? VarInt() : 0;
            fullSize = (flags & 0x80) != 0 ? VarInt() : 0;
            if (VarInt() != 0x21 || VarInt() != 1) throw new InvalidDataException("not LZMA2");
            int d = ReadRaw() & 0x3F;
            if (d > 36) throw new InvalidDataException("the dictionary is too large");
            dictSize = (2u | (uint)(d & 1)) << (d / 2 + 11);
            while (srcPos - start < left) ReadRaw();
            inBlock = true;
            return true;
        }
        long packedSize, fullSize; uint dictSize;

        void Begin(uint dictSize)
        {
            long want = Math.Max(dictSize, 1 << 16) + (1 << 21);        // room for one more chunk
            if (dict == null || dict.LongLength < want) dict = new byte[want];
            dictPos = 0; outFrom = 0; dictFull = false; needDict = true; needProps = true;
            inBlock = true;
        }

        void NextChunk()
        {
            int c = ReadRaw();
            if (c == 0)
            {
                inBlock = false;
                if (alone) { ended = true; return; }
                while ((srcPos - blockStart) % 4 != 0) ReadRaw();
                for (int i = 0; i < checkSize; i++) ReadRaw();
                return;
            }
            if (c == 1 || c >= 0xE0) { dictPos = 0; outFrom = 0; dictFull = false; needDict = false; lzmaPos = 0; }
            else if (needDict) throw new InvalidDataException("no dictionary");
            if (c < 0x80)
            {
                if (c > 2) throw new InvalidDataException("bad chunk");
                int n = (ReadRaw() << 8 | ReadRaw()) + 1;
                ReadRaw(inBuf, n);
                for (int i = 0; i < n; i++) Put(inBuf[i]);
                lzmaPos += n;
                return;
            }
            int size = ((c & 0x1F) << 16 | ReadRaw() << 8 | ReadRaw()) + 1;
            int packed = (ReadRaw() << 8 | ReadRaw()) + 1;
            if (c >= 0xC0)
            {
                int p = ReadRaw();
                if (p > 224) throw new InvalidDataException("bad properties");
                pb = p / 45; p %= 45; lp = p / 9; lc = p % 9; needProps = false;
                if (lc + lp > 4) throw new InvalidDataException("bad properties");
                ResetState();
            }
            else if (needProps) throw new InvalidDataException("no properties");
            else if (c >= 0xA0) ResetState();
            ReadRaw(rc, packed);
            if (rc[0] != 0) throw new InvalidDataException("bad data");
            code = (uint)(rc[1] << 24 | rc[2] << 16 | rc[3] << 8 | rc[4]); range = 0xFFFFFFFF; rcPos = 5;
            Decode(size);
            if (rcPos > packed) throw new InvalidDataException("bad data");
        }

        void ResetState()
        {
            Fill(lit); Fill(isMatch); Fill(isRep); Fill(isRepG0); Fill(isRepG1); Fill(isRepG2); Fill(isRep0Long); Fill(posSlot); Fill(posSpec); Fill(align);
            lenDec.Reset(); repLen.Reset(); state = 0; rep0 = rep1 = rep2 = rep3 = 0;
        }

        void Put(byte b) { dict[dictPos++] = b; if (dictPos == dict.Length) { dictPos = 0; dictFull = true; } }

        uint Bit(ushort[] p, int i)
        {
            uint v = p[i], bound = (range >> 11) * v, bit;
            if (code < bound) { range = bound; p[i] = (ushort)(v + ((2048 - v) >> 5)); bit = 0; }
            else { range -= bound; code -= bound; p[i] = (ushort)(v - (v >> 5)); bit = 1; }
            if (range < 1u << 24) { range <<= 8; code = code << 8 | rc[rcPos++]; }
            return bit;
        }

        uint Bit(ref ushort p)
        {
            uint v = p, bound = (range >> 11) * v, bit;
            if (code < bound) { range = bound; p = (ushort)(v + ((2048 - v) >> 5)); bit = 0; }
            else { range -= bound; code -= bound; p = (ushort)(v - (v >> 5)); bit = 1; }
            if (range < 1u << 24) { range <<= 8; code = code << 8 | rc[rcPos++]; }
            return bit;
        }

        uint Tree(ushort[] p, int from, int bits)
        {
            uint m = 1;
            for (int i = 0; i < bits; i++) m = m << 1 | Bit(p, from + (int)m);
            return m - (1u << bits);
        }

        uint Reverse(ushort[] p, int from, int bits)
        {
            uint m = 1, v = 0;
            for (int i = 0; i < bits; i++) { uint b = Bit(p, from + (int)m); m = m << 1 | b; v |= b << i; }
            return v;
        }

        uint Direct(int bits)
        {
            uint v = 0;
            while (bits-- > 0)
            {
                range >>= 1; code -= range;
                uint t = 0u - (code >> 31);
                code += range & t;
                if (range < 1u << 24) { range <<= 8; code = code << 8 | rc[rcPos++]; }
                v = (v << 1) + t + 1;
            }
            return v;
        }

        int MatchLength(Len l, int posState)
        {
            if (Bit(ref l.choice) == 0) return (int)Tree(l.low, posState << 3, 3);
            if (Bit(ref l.choice2) == 0) return 8 + (int)Tree(l.mid, posState << 3, 3);
            return 16 + (int)Tree(l.high, 0, 8);
        }

        void Decode(int left)
        {
            byte[] d = dict; int size = d.Length; int pbMask = (1 << pb) - 1, lpMask = (1 << lp) - 1;
            while (left > 0)
            {
                int posState = lzmaPos & pbMask;
                if (Bit(isMatch, (state << 4) + posState) == 0)
                {
                    int prev = dictPos > 0 ? d[dictPos - 1] : dictFull ? d[size - 1] : 0;
                    int at = 0x300 * (((lzmaPos & lpMask) << lc) + (prev >> (8 - lc)));
                    uint m = 1;
                    if (state >= 7)
                    {
                        int from = dictPos - (int)rep0 - 1; if (from < 0) from += size;
                        uint matched = d[from];
                        do
                        {
                            uint mb = matched >> 7 & 1; matched <<= 1;
                            uint b = Bit(lit, at + (int)((1 + mb << 8) + m));
                            m = m << 1 | b;
                            if (mb != b) break;
                        } while (m < 0x100);
                    }
                    while (m < 0x100) m = m << 1 | Bit(lit, at + (int)m);
                    d[dictPos++] = (byte)m; if (dictPos == size) { dictPos = 0; dictFull = true; }
                    state = state < 4 ? 0 : state < 10 ? state - 3 : state - 6;
                    left--; lzmaPos++;
                    continue;
                }
                int len;
                if (Bit(isRep, state) != 0)
                {
                    if (Bit(isRepG0, state) == 0)
                    {
                        if (Bit(isRep0Long, (state << 4) + posState) == 0)
                        {
                            state = state < 7 ? 9 : 11;
                            Copy(1); left--; lzmaPos++;
                            continue;
                        }
                    }
                    else
                    {
                        uint dist;
                        if (Bit(isRepG1, state) == 0) dist = rep1;
                        else { if (Bit(isRepG2, state) == 0) dist = rep2; else { dist = rep3; rep3 = rep2; } rep2 = rep1; }
                        rep1 = rep0; rep0 = dist;
                    }
                    len = MatchLength(repLen, posState);
                    state = state < 7 ? 8 : 11;
                }
                else
                {
                    rep3 = rep2; rep2 = rep1; rep1 = rep0;
                    len = MatchLength(lenDec, posState);
                    state = state < 7 ? 7 : 10;
                    int ls = len > 3 ? 3 : len;
                    uint slot = Tree(posSlot, ls << 6, 6);
                    if (slot < 4) rep0 = slot;
                    else
                    {
                        int bits = (int)(slot >> 1) - 1;
                        rep0 = (2 | slot & 1) << bits;
                        if (slot < 14) rep0 += Reverse(posSpec, (int)(rep0 - slot), bits);
                        else { rep0 += Direct(bits - 4) << 4; rep0 += Reverse(align, 0, 4); }
                    }
                }
                len += 2;
                if (len > left || !dictFull && rep0 >= dictPos || rep0 >= size) throw new InvalidDataException("bad data");
                Copy(len); left -= len; lzmaPos += len;
            }
        }
        int lzmaPos;

        void Copy(int len)
        {
            byte[] d = dict; int size = d.Length;
            if (!dictFull && rep0 >= dictPos) throw new InvalidDataException("bad data");
            int from = dictPos - (int)rep0 - 1; if (from < 0) from += size;
            if (rep0 + 1 >= len && from + len < size && dictPos + len < size) { Buffer.BlockCopy(d, from, d, dictPos, len); dictPos += len; return; }
            while (len-- > 0)
            {
                d[dictPos++] = d[from++];
                if (from == size) from = 0;
                if (dictPos == size) { dictPos = 0; dictFull = true; }
            }
        }

        public override int Read(byte[] b, int off, int count)
        {
            if (count <= 0) return 0;
            while (outFrom == dictPos)
            {
                if (ended) return 0;
                if (!inBlock) { if (!NextBlock()) return 0; Begin(dictSize); }
                NextChunk();
            }
            int n = Math.Min(count, outFrom < dictPos ? dictPos - outFrom : dict.Length - outFrom);
            Buffer.BlockCopy(dict, outFrom, b, off, n);
            outFrom += n; if (outFrom == dict.Length) outFrom = 0;
            unpacked += n;
            return n;
        }

        public override bool CanRead { get { return true; } }
        public override bool CanSeek { get { return false; } }
        public override bool CanWrite { get { return false; } }
        public override long Length { get { throw new NotSupportedException(); } }
        public override long Position { get { return unpacked; } set { throw new NotSupportedException(); } }
        public override void Flush() { }
        public override long Seek(long o, SeekOrigin w) { throw new NotSupportedException(); }
        public override void SetLength(long v) { throw new NotSupportedException(); }
        public override void Write(byte[] b, int o, int c) { throw new NotSupportedException(); }
    }
}
