using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace HomeLens;

public sealed partial class Library
{
	public sealed record Snapshot
	{
		public Item[] Items { get; init; }

		public Dictionary<string, Item> Lookup { get; init; }

		public Dictionary<string, Source> Sources { get; init; }

		private readonly Lazy<ILookup<string, Item>> videos;
		internal Lazy<FolderIndex> Folders { get; }
		internal string Revision { get; } = Guid.NewGuid().ToString("N");

		public Snapshot(Item[] Items, Dictionary<string, Item> Lookup, Dictionary<string, Source> Sources)
		{
			this.Items = Items;
			this.Lookup = Lookup;
			this.Sources = Sources;
			Folders = new Lazy<FolderIndex>(() => new FolderIndex(Items));
			videos = new Lazy<ILookup<string, Item>>(() => Items.Where((Item i) => i.Video).ToLookup<Item, string>(FolderKey, StringComparer.OrdinalIgnoreCase));
		}

		private static string FolderKey(Item item)
		{
			return item.Root + "\\" + Path.GetDirectoryName(item.Relative);
		}

		public IEnumerable<Item> Siblings(Item video)
		{
			return videos.Value[FolderKey(video)];
		}

		[CompilerGenerated]
		private bool PrintMembers(StringBuilder builder)
		{
			RuntimeHelpers.EnsureSufficientExecutionStack();
			builder.Append("Items = ");
			builder.Append(Items);
			builder.Append(", Lookup = ");
			builder.Append(Lookup);
			builder.Append(", Sources = ");
			builder.Append(Sources);
			return true;
		}

		[CompilerGenerated]
		public void Deconstruct(out Item[] Items, out Dictionary<string, Item> Lookup, out Dictionary<string, Source> Sources)
		{
			Items = this.Items;
			Lookup = this.Lookup;
			Sources = this.Sources;
		}
	}

	public volatile Snapshot View = new Snapshot(Array.Empty<Item>(), new Dictionary<string, Item>(), new Dictionary<string, Source>());

	public readonly Cache CacheStore;

	public readonly Media Renderer;

	private readonly string folder;

	private readonly List<Source> roots;

	private readonly object gate = new object();

	private readonly CancellationToken stop;

	public volatile string Status = "准备就绪";

	public volatile bool Busy;

	private volatile bool requested;

	private Task worker = Task.CompletedTask;

	public Task Finished
	{
		get
		{
			lock (gate)
			{
				return worker;
			}
		}
	}

	public Library(Cache cache, string parent, CancellationToken ct)
	{
		folder = Path.Combine(parent, ".HomeLens-v1");
		CacheStore = cache;
		Renderer = new Media(cache, ct);
		stop = ct;
		roots = Storage.Load(FileFor("sources"), new List<Source>());
		foreach (Source s in roots)
		{
			if (!Guid.TryParseExact(s.Id, "N", out var _) || Path.IsPathRooted(s.Folder) || ((ReadOnlySpan<string>)s.Folder.Split((ReadOnlySpan<char>)new char[2] { '\\', '/' })).Contains(".."))
			{
				throw new IOException("目录索引无效");
			}
		}
		IEnumerable<Item> items = roots.SelectMany((Source source) => Storage.Load(FileFor(source.Id), Array.Empty<Item>()));
		Publish(items);
		Mount();
	}

	private string FileFor(string name)
	{
		return Path.Combine(folder, name + ".json");
	}

	private void Publish(IEnumerable<Item> items)
	{
		Item[] list = items.OrderByDescending((Item x) => x.Ticks).ThenBy<Item, string>((Item x) => x.Id, StringComparer.Ordinal).ToArray();
		View = new Snapshot(list, list.ToDictionary((Item x) => x.Id), roots.ToDictionary((Source s) => s.Id));
	}

	public void Add(Source src)
	{
		lock (gate)
		{
			if (roots.Any((Source r) => r.Volume == src.Volume && (Under(src.Folder, r.Folder) || Under(r.Folder, src.Folder))))
			{
				throw new IOException("此文件夹与现有图库重叠");
			}
			Storage.Save(FileFor("sources"), roots.Append(src).ToArray());
			roots.Add(src);
			View = View with
			{
				Sources = roots.ToDictionary((Source s) => s.Id)
			};
		}
	}

	private static bool Under(string path, string parent)
	{
		if (!(parent == "."))
		{
			return (path + "\\").StartsWith(parent + "\\", StringComparison.OrdinalIgnoreCase);
		}
		return true;
	}

	public void Remove(string id)
	{
		lock (gate)
		{
			Source src = roots.First((Source r) => r.Id == id);
			Storage.Save(FileFor("sources"), roots.Where((Source s) => s != src).ToArray());
			roots.Remove(src);
			src.Mounted = null;
			Publish(View.Items.Where((Item i) => i.Root != id));
		}
	}

	public bool Mount()
	{
		var mounts = (from d in DriveInfo.GetDrives()
			where d.DriveType == DriveType.Fixed || d.DriveType == DriveType.Removable
			select (drive: d.Name, id: Source.VolumeId(d.Name))).ToArray();
		bool changed = false;
		foreach (Source src in View.Sources.Values)
		{
			string drive = mounts.FirstOrDefault(d => d.id == src.Volume).drive;
			string path = ((drive == null) ? null : Path.GetFullPath(Path.Combine(drive, src.Folder)));
			if (path != null && (!Directory.Exists(path) || !Source.Safe(path)))
			{
				path = null;
			}
			if (path != src.Mounted)
			{
				changed = true;
			}
			src.Mounted = path;
		}
		return changed;
	}

	public Task Scan(bool all=true)
	{
		lock (gate)
		{
			full|=all;requested = true;
			if (Busy)
			{
				return worker;
			}
			Busy = true;
			return worker = Task.Run(delegate
			{
				while (true)
				{
					lock (gate)
					{
						if (!requested || stop.IsCancellationRequested)
						{
							Busy = false;
							break;
						}
						requested = false;
					}
					try
					{
						Round();
					}
					catch (OperationCanceledException)
					{
						Status = "扫描已停止";
					}
					catch (Exception ex2)
					{
						Status = "扫描中断 · " + ex2.Message;
					}
				}
			});
		}
	}

	private void Round()
	{
		bool all;
        lock(gate){all=full;full=false;}
        if(all)Mount();
        var batch=new Dictionary<string,string[]>();
        lock(dirty){foreach(var pair in dirty)batch[pair.Key]=pair.Value.Keys.ToArray();dirty.Clear();}
        int skipped = 0;
		foreach (Source src in View.Sources.Values)
		{
			string path = src.Mounted;
			if (path == null)
			{
				continue;
			}
			try
			{
				if(!all){
                    if(!batch.TryGetValue(src.Id,out var paths))continue;
                    if(!paths.Contains("")&&ApplyFiles(src,path,paths))continue;
                }
                Status = "正在索引 · " + src.Label;
				List<Item> list = new List<Item>();
				Stack<DirectoryInfo> dirs = new Stack<DirectoryInfo>();
				dirs.Push(new DirectoryInfo(path));
				EnumerationOptions options = new EnumerationOptions
				{
					IgnoreInaccessible = true,
					AttributesToSkip = (FileAttributes.Hidden | FileAttributes.System | FileAttributes.ReparsePoint)
				};
				DirectoryInfo dir;
				while (dirs.TryPop(out dir))
				{
					stop.ThrowIfCancellationRequested();
					if (src.Mounted != path)
					{
						throw new IOException();
					}
					foreach (FileSystemInfo entry in dir.EnumerateFileSystemInfos("*", options))
					{
						if (entry is DirectoryInfo sub)
						{
							if (!entry.Name.Equals(".HomeLens-v1", StringComparison.OrdinalIgnoreCase))
							{
								dirs.Push(sub);
							}
						}
						else if (entry is FileInfo file && (Media.Photos.Contains(file.Extension) || Media.Videos.Contains(file.Extension)))
						{
							list.Add(Item.From(src, path, file));
							if (list.Count % 500 == 0)
							{
								stop.ThrowIfCancellationRequested();
								Status = $"正在索引 · {src.Label}  {list.Count:N0} 项";
							}
						}
					}
				}
				if (!Directory.Exists(path) || src.Mounted != path || Source.VolumeId(Path.GetPathRoot(path)) != src.Volume)
				{
					continue;
				}
                Commit(src,list);
			}
			catch (IOException)
			{
				skipped++;
			}
			catch (UnauthorizedAccessException)
			{
				skipped++;
			}
		}
        Status = $"索引完成 · {View.Items.Length:N0} 项 · 浏览时按需生成预览"
            + (skipped==0 ? "" : $" · {skipped} 个目录未完成");
    }
}
