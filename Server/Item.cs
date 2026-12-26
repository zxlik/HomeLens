using System;
using System.IO;
using System.Security.Cryptography;
using System.Text;

namespace HomeLens;

public sealed record Item(string Id, string Root, string Relative, long Ticks, long Size, bool Video, long Added=0)
{
	public static Item From(Source src, string folder, FileInfo file)
	{
		string rel = Path.GetRelativePath(folder, file.FullName);
		string ver = $"{src.Id}|{rel}|{file.LastWriteTimeUtc.Ticks}|{file.Length}";
		return new Item(Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(ver)).AsSpan(0, 16)), src.Id, rel, file.LastWriteTimeUtc.Ticks, file.Length, Media.Videos.Contains(file.Extension));
	}
}
