using System.IO;
using System.Text.Json;

namespace HomeLens;

public static class Storage
{
	public static void Save<T>(string file, T data)
	{
		using (FileStream f = File.Create(file + ".new"))
		{
			JsonSerializer.Serialize(f, data);
		}
		File.Move(file + ".new", file, overwrite: true);
	}

	public static T Load<T>(string file, T fallback)
	{
		if (!File.Exists(file))
		{
			return fallback;
		}
		using FileStream stream = File.OpenRead(file);
		T val = JsonSerializer.Deserialize<T>(stream);
		if (val == null)
		{
			throw new IOException("索引读取失败");
		}
		return val;
	}
}
