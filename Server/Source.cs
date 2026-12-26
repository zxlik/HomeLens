using System;
using System.Collections.Generic;
using System.IO;
using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.Json.Serialization;

namespace HomeLens;

public sealed record Source(string Id, string Volume, string Folder, string Label)
{
	[JsonIgnore]
	public volatile string? Mounted;

	public static Source Create(string folder, string label)
	{
		string full = Path.TrimEndingDirectorySeparator(Path.GetFullPath(folder));
		string? pathRoot = Path.GetPathRoot(full);
		if (pathRoot.Length != 3 || !Directory.Exists(full) || !Safe(full))
		{
			throw new IOException("请选择本机硬盘中的真实目录，请避开链接和缓存");
		}
		string volume = VolumeId(pathRoot) ?? throw new IOException("无法识别本机卷标识，请确认硬盘已就绪");
		string rel = Path.GetRelativePath(pathRoot, full);
		return new Source(Guid.NewGuid().ToString("N"), volume, rel, label.Trim())
		{
			Mounted = full
		};
	}

	[DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
	private static extern bool GetVolumeNameForVolumeMountPoint(string root, StringBuilder volume, int length);

	public static string? VolumeId(string root)
	{
		StringBuilder b = new StringBuilder(128);
		if (!GetVolumeNameForVolumeMountPoint(root, b, 128))
		{
			return null;
		}
		return b.ToString();
	}

	public static bool Safe(string path)
	{
		try
		{
			for (string p = path; p != null; p = Path.GetDirectoryName(p))
			{
				if (Path.GetFileName(p).Equals(".HomeLens-v1", StringComparison.OrdinalIgnoreCase) || (File.GetAttributes(p) & FileAttributes.ReparsePoint) != FileAttributes.None)
				{
					return false;
				}
			}
			return true;
		}
		catch
		{
			return false;
		}
	}

	public string? Resolve(Item item)
	{
		string folder = Mounted;
		if (folder == null || item.Root != Id || VolumeId(Path.GetPathRoot(folder)) != Volume)
		{
			return null;
		}
		string path = Path.GetFullPath(Path.Combine(folder, item.Relative));
		if (!path.StartsWith(Path.EndsInDirectorySeparator(folder) ? folder : (folder + "\\"), StringComparison.OrdinalIgnoreCase) || !Safe(path))
		{
			return null;
		}
		FileInfo f = new FileInfo(path);
		if (!f.Exists || f.Length != item.Size || f.LastWriteTimeUtc.Ticks != item.Ticks)
		{
			return null;
		}
		return path;
	}
}
