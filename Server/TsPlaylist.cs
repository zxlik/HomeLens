using System;
using System.Buffers;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace HomeLens;

// HLS byteranges point directly at the indexed source, never at temporary clips.
// Keep only the most recent playlists, keyed by the library's versioned item id.
internal sealed class TsPlaylist
{
    private const int Packet = 188;
    private readonly SemaphoreSlim gate = new(1);
    private readonly Dictionary<string, string> recent = new();

    internal async Task<string> Get(Item item, string path, CancellationToken ct)
    {
        await gate.WaitAsync(ct);
        try
        {
            if (recent.TryGetValue(item.Id, out var cached)) return cached;
            var index = new Index();
            using var input = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read,
                4096, FileOptions.Asynchronous | FileOptions.SequentialScan);
            const int chunk = 4096 * Packet;
            byte[] buffer = ArrayPool<byte>.Shared.Rent(chunk);
            try
            {
                long pos = 0;
                while (pos + Packet <= item.Size)
                {
                    int bytes = (int)Math.Min(chunk, (item.Size - pos) / Packet * Packet);
                    await input.ReadExactlyAsync(buffer.AsMemory(0, bytes), ct);
                    index.Read(buffer.AsSpan(0, bytes), pos);
                    pos += bytes;
                }
            }
            finally { ArrayPool<byte>.Shared.Return(buffer); }
            var result = index.Finish(item);
            if (recent.Count >= 24) recent.Remove(recent.Keys.First());
            recent[item.Id] = result;
            return result;
        }
        finally { gate.Release(); }
    }

    private sealed class Index
    {
        private readonly List<(long Offset, long Time)> cuts = new();
        private long pat = -1, first = -1, high = -1, wrap, frame = 3600;
        private int videoPid = -1;
        private bool streamHasKey;
        private const long Clock = 90000;

        internal void Read(ReadOnlySpan<byte> block, long pos)
        {
            for (int i = 0; i < block.Length; i += Packet)
            {
                var p = block.Slice(i, Packet);
                if (p[0] != 0x47) throw new InvalidDataException("非标准 TS 包长");
                if ((p[1] & 0xc0) != 0x40 || (p[3] & 0x10) == 0) continue;
                int pid = ((p[1] & 31) << 8) | p[2];
                if (pid == 0) { pat = pos + i; continue; }
                if (videoPid != -1 && pid != videoPid) continue;
                int extra = (p[3] & 32) != 0 ? p[4] + 1 : 0;
                if (extra + 18 > Packet) continue;
                var pes = p[(4 + extra)..];
                if (pes[0] != 0 || pes[1] != 0 || pes[2] != 1 || (pes[3] & 240) != 224 ||
                    (pes[7] & 128) == 0 || pes[8] < 5) continue;
                videoPid = pid;
                long time = wrap + (((long)pes[9] & 14) << 29) + (pes[10] << 22)
                    + ((pes[11] & 254) << 14) + (pes[12] << 7) + (pes[13] >> 1);
                if (high - time > 1L << 32) { wrap += 1L << 33; time += 1L << 33; }
                if (first < 0) { first = time; cuts.Add((0, time)); }
                if (high >= 0 && (time < high - 5 * Clock || time > high + 30 * Clock))
                    throw new InvalidDataException("时间戳不连续");
                if (time > high && time - high < Clock / 5) frame = time - high;
                high = Math.Max(high, time);
                bool key = extra >= 2 && (p[5] & 64) != 0;
                if (!key && pes[8] + 9 < pes.Length)
                {
                    var data = pes[(pes[8]+9)..];
                    for (int n = 0; n + 3 < data.Length; n++)
                        if (data[n] == 0 && data[n+1] == 0 && data[n+2] == 1 && (data[n+3] & 31) == 5)
                        { key = true; break; }
                }
                if (!key || pat < 0) continue;
                if (!streamHasKey) { streamHasKey = true; continue; }
                if (pat > cuts[^1].Offset && time - cuts[^1].Time >= 2 * Clock && pos+i-pat <= Packet * 64)
                    cuts.Add((pat, time));
            }
        }

        internal string Finish(Item item)
        {
            if (!streamHasKey || cuts.Count == 0 || high <= first) throw new InvalidDataException();
            cuts.Add((item.Size, high + frame));
            var body = new StringBuilder();
            int max = 1;
            for (int i=1; i<cuts.Count; i++)
            {
                var (offset, time) = cuts[i-1];
                long bytes = cuts[i].Offset - offset;
                double duration = (cuts[i].Time - time) / (double)Clock;
                if (duration <= 0 || bytes > 48L * 1024 * 1024) throw new InvalidDataException();
                max = Math.Max(max, (int)Math.Ceiling(duration));
                body.Append("#EXTINF:").Append(duration.ToString("F6",CultureInfo.InvariantCulture)).Append(",\n")
                    .Append("#EXT-X-BYTERANGE:").Append(bytes).Append('@').Append(offset).Append('\n')
                    .Append("/file/").Append(item.Id).Append('\n');
            }
            return $"#EXTM3U\n#EXT-X-VERSION:4\n#EXT-X-TARGETDURATION:{max}\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-MEDIA-SEQUENCE:0\n"
                + body + "#EXT-X-ENDLIST\n";
        }
    }
}
