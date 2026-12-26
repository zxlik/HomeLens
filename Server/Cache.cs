using System;
using System.Buffers;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;

namespace HomeLens;

public sealed class Cache : IDisposable
{
	private record Entry(string Key, long Seq, string Path, long Bytes);

	public const long Limit = 200000000000L;

	public const long Reserve = 268435456L;

	public const string DirName = ".HomeLens-v1";

	private readonly object gate = new object();

	private readonly string root;

	private readonly long limit;

	private readonly Func<long> free;

	private readonly FileStream owner;

	private long used;

	private long pending;

	private long seq;

	private long evictions;

	private readonly SortedDictionary<long, Entry> queue = new SortedDictionary<long, Entry>();

	private readonly Dictionary<string, Entry> keys = new Dictionary<string, Entry>();

	private static readonly Regex Pattern = new Regex("^([0-9]{19})-([0-9a-f]{32}\\.(?:pair|thumb|large|mp4|remux\\.mp4))$", RegexOptions.CultureInvariant);

	// The player may follow a fragmented MP4 while the writer validates it.
	// Temporary files never enter the completed cache until Put commits them.
	private readonly Dictionary<string, string> writing = new();

	public bool Streaming(string key)
	{
		lock (gate) return writing.ContainsKey(key);
	}

	public async Task Follow(string key, Stream destination, CancellationToken ct)
	{
		FileStream input;
		string temp;
		lock (gate)
		{
			if (writing.TryGetValue(key, out temp))
			{
				CheckPath(temp);
				RejectLink(temp);
				input = new FileStream(temp, FileMode.Open, FileAccess.Read,
					FileShare.ReadWrite | FileShare.Delete, 65536, FileOptions.Asynchronous);
			}
			else input = Open(key) ?? throw new IOException("兼容视频尚未就绪");
		}
		using (input)
		{
			var buffer = new byte[65536];
			while (true)
			{
				int n = await input.ReadAsync(buffer, ct);
				if (n > 0)
				{
					await destination.WriteAsync(buffer.AsMemory(0, n), ct);
					continue;
				}
				lock (gate)
				{
					if (temp == null || !writing.TryGetValue(key, out var current) || current != temp)
					{
						if (input.Position < input.Length) continue;
						return;
					}
				}
				await Task.Delay(125, ct);
			}
		}
	}

	public (long bytes, long evicted) Stats
	{
		get
		{
			lock (gate)
			{
				return (bytes: used + pending, evicted: evictions);
			}
		}
	}

	public Cache(string folder, long capacity = 200000000000L, Func<long>? available = null)
	{
		root = Path.Combine(Path.GetFullPath(folder), ".HomeLens-v1");
		limit = capacity;
		DriveInfo drive = new DriveInfo(Path.GetPathRoot(root));
		free = available ?? ((Func<long>)(() => drive.AvailableFreeSpace));
		Directory.CreateDirectory(root);
		RejectLink(root);
		string marker = Path.Combine(root, "owner.txt");
		if (!File.Exists(marker))
		{
			if (Directory.EnumerateFileSystemEntries(root).Any())
			{
				throw new IOException("请选择空的缓存位置");
			}
			File.WriteAllText(marker, "HomeLens preview cache v1");
		}
		RejectLink(marker);
		if (File.ReadAllText(marker) != "HomeLens preview cache v1")
		{
			throw new IOException("缓存标记异常");
		}
		owner = File.Open(marker, FileMode.Open, FileAccess.Read, FileShare.None);
		try
		{
			foreach (string dir in Directory.EnumerateDirectories(root))
			{
				if (!Regex.IsMatch(Path.GetFileName(dir), "^[0-9a-f]{2}$"))
				{
					continue;
				}
				RejectLink(dir);
				foreach (FileInfo info in new DirectoryInfo(dir).EnumerateFiles())
				{
					if (info.Attributes.HasFlag(FileAttributes.ReparsePoint))
					{
						continue;
					}
					if (Regex.IsMatch(info.Name, "^temp-[a-f0-9]{32}\\.part$"))
					{
						info.Delete();
						continue;
					}
					Match m = Pattern.Match(info.Name);
					if (m.Success && m.Groups[2].Value.StartsWith(info.Directory.Name, StringComparison.Ordinal))
					{
						long n = long.Parse(m.Groups[1].Value);
						Entry e = new Entry(m.Groups[2].Value, n, info.FullName, info.Length);
						keys.Add(e.Key, e);
						queue.Add(n, e);
						seq = Math.Max(n, seq);
						used += e.Bytes;
					}
				}
			}
			lock (gate)
			{
				Trim(0L, checkFree: false);
			}
		}
		catch
		{
			owner.Dispose();
			throw;
		}
	}

	private static void RejectLink(string path)
	{
		if ((File.GetAttributes(path) & FileAttributes.ReparsePoint) != FileAttributes.None)
		{
			throw new IOException("缓存目录内存在链接");
		}
	}

	private void CheckPath(string path)
	{
		RejectLink(root);
		RejectLink(Path.GetDirectoryName(path));
	}

	public bool Has(string key)
	{
		lock (gate)
		{
			return keys.ContainsKey(key);
		}
	}

	private void Forget(Entry e)
	{
		keys.Remove(e.Key);
		queue.Remove(e.Seq);
		used -= e.Bytes;
	}

	public FileStream? Open(string key)
	{
		lock (gate)
		{
			if (!keys.TryGetValue(key, out Entry e))
			{
				return null;
			}
			try
			{
				CheckPath(e.Path);
				RejectLink(e.Path);
				return File.Open(e.Path, FileMode.Open, FileAccess.Read, FileShare.Read|FileShare.Delete);
			}
			catch (FileNotFoundException)
			{
				Forget(e);
				return null;
			}
		}
	}

	private void Trim(long incoming, bool checkFree)
	{
		if (incoming > limit - pending)
		{
			throw new IOException("单次生成内容超过缓存预算");
		}
		while (used + pending + incoming > limit)
		{
			if (queue.Count == 0)
			{
				throw new IOException("硬盘剩余空间不足，已暂停写入缓存");
			}
			Entry e = queue.First().Value;
			CheckPath(e.Path);
			if (File.Exists(e.Path))
			{
				RejectLink(e.Path);
				File.Delete(e.Path);
			}
			Forget(e);
			evictions++;
		}
		if (checkFree && free() < 268435456 + incoming)
		{
			throw new InsufficientSpaceException("硬盘空间不足，已暂停写入缓存");
		}
	}

	public async Task Put(string key, Stream source, CancellationToken ct, long? knownSize = null, Func<Task>? validate = null)
	{
		if (!Pattern.IsMatch("0000000000000000000-" + key))
		{
			throw new ArgumentException("缓存编号无效");
		}
		if (knownSize > limit)
		{
			throw new IOException("文件太大");
		}
		string dir = Path.Combine(root, key.Substring(0, 2));
		string temp = Path.Combine(dir, "temp-" + Guid.NewGuid().ToString("N") + ".part");
		lock (gate)
		{
			if (keys.ContainsKey(key))
			{
				return;
			}
			RejectLink(root);
			Directory.CreateDirectory(dir);
			CheckPath(temp);
		}
		long size = 0L;
		bool committed = false;
		try
		{
			bool movie = key.EndsWith(".mp4", StringComparison.Ordinal);
			using (FileStream dst = new FileStream(temp, FileMode.CreateNew, FileAccess.Write, movie ? FileShare.Read : FileShare.None, 1))
			{
				byte[] chunk = ArrayPool<byte>.Shared.Rent(262144);
				try
				{
					int n;
					while ((n = await source.ReadAsync(chunk, ct)) > 0)
					{
						lock (gate)
						{
							Trim(n, checkFree: true);
							dst.Write(chunk, 0, n);
							pending += n;
							size += n;
							if (movie && size >= 8192) writing.TryAdd(key, temp);
						}
					}
				}
				finally
				{
					ArrayPool<byte>.Shared.Return(chunk);
				}
			}
			if (validate != null)
			{
				await validate();
			}
			ct.ThrowIfCancellationRequested();
			if (size == 0L || (knownSize.HasValue && size != knownSize))
			{
				throw new IOException("预览生成不完整");
			}
			lock (gate)
			{
				if (!keys.ContainsKey(key))
				{
					CheckPath(temp);
					seq = Math.Max(DateTime.UtcNow.Ticks, seq + 1);
					Entry e = new Entry(key, seq, Path.Combine(dir, $"{seq:D19}-{key}"), size);
					File.Move(temp, e.Path);
					writing.Remove(key);
					committed = true;
					keys[key] = e;
					queue[seq] = e;
					pending -= size;
					used += size;
				}
			}
		}
		finally
		{
			if (!committed)
			{
				lock (gate)
				{
					CheckPath(temp);
					if (writing.TryGetValue(key, out var current) && current == temp) writing.Remove(key);
					pending -= size;
					File.Delete(temp);
				}
			}
		}
	}

	public void Dispose()
	{
		owner.Dispose();
	}
}
