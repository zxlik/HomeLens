using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Net;
using System.Security.Cryptography;
using System.Threading.Tasks;
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Hosting.Server;
using Microsoft.AspNetCore.Hosting.Server.Features;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Server.Kestrel.Core;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Microsoft.Net.Http.Headers;

namespace HomeLens;

public sealed class GalleryServer(Library lib, Endpoint endpoint, PasswordHash? password=null)
{
	private static readonly StringComparer EpisodeOrder = StringComparer.Create(CultureInfo.GetCultureInfo("zh-CN"), CompareOptions.IgnoreCase | CompareOptions.NumericOrdering);

	private readonly string session = Convert.ToHexString(RandomNumberGenerator.GetBytes(32));

	private readonly Dictionary<string, (int count, DateTime until)> attempts = new Dictionary<string, (int, DateTime)>();

	private readonly object jobGate = new object();

	private readonly Dictionary<string, string> jobs = new Dictionary<string, string>();

	private WebApplication? app;

	public string Code { get; } = RandomNumberGenerator.GetInt32(100000, 1000000).ToString();

	public string Url { get; private set; } = "";

	public async Task Stop()
	{
		Task? pending;
		lock (jobGate) { stopping = true; pending = worker; }
		shutdown.Cancel();
		if (pending != null) await pending;
		if (app != null)
		{
			await app.StopAsync(TimeSpan.FromSeconds(3L));
			await app.DisposeAsync();
		}
	}

	public async Task Start(int port = 19280)
	{
		WebApplicationBuilder b = WebApplication.CreateEmptyBuilder(new WebApplicationOptions
		{
			ApplicationName = typeof(GalleryServer).Assembly.GetName().Name
		});
		b.Logging.ClearProviders();
		b.WebHost.UseKestrelCore().ConfigureKestrel(delegate(KestrelServerOptions k)
		{
			k.AddServerHeader = false;
			k.Limits.MaxRequestBodySize = 1024L;
			k.Listen(endpoint.Ip, port);
		});
		b.Services.AddRouting();
		WebApplication web = (app = b.Build());
		web.Use(async delegate(HttpContext ctx, RequestDelegate next)
		{
			HttpRequest req = ctx.Request;
			IPAddress ip = ctx.Connection.RemoteIpAddress;
			HttpResponse res = ctx.Response;
			res.Headers["X-Content-Type-Options"] = "nosniff";
			res.Headers["Referrer-Policy"] = "no-referrer";
			res.Headers["Content-Security-Policy"] = "default-src 'self'; media-src 'self' blob:; img-src 'self' data:; style-src 'self' 'unsafe-inline'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'";
			res.Headers.CacheControl = "private, no-store";
			if (!endpoint.Accept(ip) || req.Host.Value != $"{endpoint.Ip}:{ctx.Connection.LocalPort}" || (req.Headers.Origin.Count > 0 && req.Headers.Origin != $"http://{req.Host}") || (req.Method == "POST" && req.Headers["X-HomeLens"] != "1"))
			{
				res.StatusCode = 403;
			}
			else
			{
				bool flag;
				switch (req.Path.Value)
				{
				case "/":
				case "/ui.css":
				case "/ui.js":
				case "/challenge":
                case "/resume":
                case "/pair":
				case "/mark.svg":
					flag = true;
					break;
				default:
					flag = false;
					break;
				}
				if (flag || req.Cookies["HomeLens"] == session || ValidStream(req,ip))
				{
					try
					{
						await next(ctx);
						return;
					}
					catch (Exception) when (!res.HasStarted)
					{
						res.StatusCode = 503;
						return;
					}
				}
				res.StatusCode = 401;
			}
		});
		string[] array = { "index.html", "ui.css", "ui.js", "mark.svg", "hls.min.js" };
		foreach (string file in array)
		{
			string mime = Path.GetExtension(file) switch
			{
				".css" => "text/css", 
				".js" => "application/javascript", 
				".svg" => "image/svg+xml", 
				_ => "text/html", 
			};
			web.MapGet((file == "index.html") ? "/" : ("/" + file), (Func<IResult>)(() => Results.Stream(typeof(GalleryServer).Assembly.GetManifestResourceStream("HomeLens.web." + file), mime)));
		}
		var challenges=new Dictionary<string,(string ip,DateTime expiry)>();
        byte[] RememberKey()=>HMACSHA256.HashData(Convert.FromBase64String(password!.Digest),"HomeLens remember v1"u8);
        web.MapPost("/challenge",(HttpContext c)=>{
            if(password==null)return Results.Unauthorized();
            string nonce=Convert.ToHexString(RandomNumberGenerator.GetBytes(32));
            lock(attempts){
                if(challenges.Count>=512)challenges.Clear();
                challenges[nonce]=(c.Connection.RemoteIpAddress.ToString(),DateTime.UtcNow.AddSeconds(30));
            }
            return Results.Text(nonce);
        });
        web.MapPost("/pair",(Func<HttpContext,Task<IResult>>)Pair);
        web.MapPost("/resume",(Func<HttpContext,Task<IResult>>)Pair);
        async Task<IResult> Pair(HttpContext c)
		{
			string ip = c.Connection.RemoteIpAddress.ToString();
			using StreamReader r = new StreamReader(c.Request.Body);
			string pin = await r.ReadToEndAsync();
			lock (attempts)
			{
				DateTime now = DateTime.UtcNow;
				if (!attempts.TryGetValue(ip, out (int, DateTime) a) || a.Item2 < now)
				{
					a = (0, now.AddMinutes(1.0));
				}
				if (a.Item1 >= 6)
				{
					return Results.StatusCode(429);
				}
				bool ok;
                if(c.Request.Path=="/resume"){
                    var parts=pin.Split(':');
                    ok=password!=null && parts.Length==2 && challenges.Remove(parts[0],out var challenge)
                        && challenge.ip==ip && challenge.expiry>DateTime.UtcNow
                        && CryptographicOperations.FixedTimeEquals(System.Text.Encoding.ASCII.GetBytes(parts[1]),
                           System.Text.Encoding.ASCII.GetBytes(Convert.ToBase64String(HMACSHA256.HashData(RememberKey(),System.Text.Encoding.ASCII.GetBytes(parts[0])))));
                }else ok=password==null?pin==Code:password.Matches(pin);
                if (!ok)
				{
					attempts[ip] = (a.Item1 + 1, a.Item2);
					return Results.Unauthorized();
				}
				attempts.Remove(ip);
                if(password!=null && c.Request.Path=="/pair" && c.Request.Query["remember"]=="1")
                    c.Response.Headers["X-HomeLens-Remember"]=Convert.ToBase64String(RememberKey());
				c.Response.Cookies.Append("HomeLens", session, new CookieOptions
				{
					HttpOnly = true,
					SameSite = Microsoft.AspNetCore.Http.SameSiteMode.Strict,
					MaxAge = TimeSpan.FromDays(30),
					Path = "/"
				});
				return Results.Ok();
			}
		}
		web.MapPost("/logout", (Func<HttpContext, IResult>)delegate(HttpContext c)
		{
			c.Response.Cookies.Delete("HomeLens");
			return Results.Ok();
		});
		// Explicit refresh is independent of directory listing, pagination and preloading.
        var refreshGate=new object();
        var scans=new Dictionary<string,Task>();
        IResult Refresh(HttpContext c){
            string id=c.Request.Query["src"].ToString();
            if(id.Length!=0&&!lib.View.Sources.ContainsKey(id))return Results.NotFound();
            lock(refreshGate){
                scans.TryGetValue(id,out var job);
                if(c.Request.Method=="POST"&&(job==null||job.IsCompleted)){
                    foreach(string old in scans.Keys.Where(k=>k.Length>0&&!lib.View.Sources.ContainsKey(k)).ToArray())scans.Remove(old);
                    scans[id]=job=lib.Refresh(id);
                }
                if(job==null)return Results.NotFound();
                if(job.IsFaulted||job.IsCanceled)return Results.StatusCode(503);
                bool offline=id.Length>0&&lib.View.Sources.TryGetValue(id,out var source)&&source.Mounted==null;
                return Results.Json(new {busy=!job.IsCompleted,offline,status=lib.Status});
            }
        }
        web.MapMethods("/refresh",new[]{"POST","GET"},(Func<HttpContext,IResult>)Refresh);
        web.MapGet("/info", (Func<IResult>)delegate
		{
			Library.Snapshot view = lib.View;
			(long, long) stats = lib.CacheStore.Stats;
			return Results.Json(new
			{
				total = view.Items.Length,
				revision = view.Revision,
				bytes = stats.Item1,
				limit = 200000000000L,
				status = lib.Status,
				busy = lib.Busy,
				roots = view.Sources.Values.Select((Source s) => new
				{
					id = s.Id,
					name = s.Label,
                    added=view.Folders.Value.Find(s.Id,"").LastAdded,
					count = view.Folders.Value.Find(s.Id, "").Count,
					online = (s.Mounted != null)
				})
			});
		});
		web.MapGet("/recent", () => {
            var view=lib.View;
            return Results.Json(view.Items.Where(x=>x.Added>0).OrderByDescending(x=>x.Added).Take(200)
                .Select(x=>new {id=x.Id,src=x.Root,root=view.Sources[x.Root].Label,dir=Path.GetDirectoryName(x.Relative),
                    name=Path.GetFileName(x.Relative),video=x.Video,added=x.Added}));
        });
        web.MapGet("/items", (Func<HttpContext, IResult>)((HttpContext c) => List(c.Request.Query)));
		web.MapGet("/browse", (Func<HttpContext, IResult>)(c => Browse(c.Request.Query)));
		web.MapGet("/episodes/{id}",(Func<string,HttpContext,IResult>)((id,c)=>{
            var view=lib.View;
            if(!view.Lookup.TryGetValue(id,out var x)||!x.Video)return Results.NotFound();
            var q=c.Request.Query;
            if(q["scope"]=="level"){
                var node=view.Folders.Value.Find(x.Root,Path.GetDirectoryName(x.Relative)??"");
                string sort=q["sort"].ToString();
                IEnumerable<Item> order=sort=="date"||sort=="old"?node.Files:node.ByName;
                if(sort=="reverse"||sort=="old")order=order.Reverse();
                return Results.Json(order.Where(v=>v.Video).Select(Describe));
            }
            return Results.Json(view.Siblings(x).OrderBy(v=>Path.GetFileNameWithoutExtension(v.Relative),EpisodeOrder)
                .ThenBy(v=>v.Relative,StringComparer.Ordinal).Select(Describe));
        }));
        web.MapGet("/folders", (Func<HttpContext, IResult>)delegate(HttpContext c)
		{
			IQueryCollection query = c.Request.Query;
			string text = query["src"].ToString();
			string text2 = query["folder"].ToString();
			if (text.Length != 32 || text2.Length > 2048)
			{
				return Results.BadRequest();
			}
			SortedSet<string> sortedSet = new SortedSet<string>(StringComparer.CurrentCultureIgnoreCase);
			Item[] items = lib.View.Items;
			foreach (Item item in items)
			{
				if (!(item.Root != text) && item.Relative.StartsWith(text2, StringComparison.OrdinalIgnoreCase))
				{
					int num2 = item.Relative.IndexOf('\\', text2.Length);
					if (num2 > text2.Length)
					{
						string relative = item.Relative;
						int length = text2.Length;
						sortedSet.Add(relative.Substring(length, num2 - length));
					}
				}
			}
			return Results.Json(sortedSet);
		});
		web.MapGet("/frame/{id}/{second:int}",async Task<IResult>(string id,int second,HttpContext ctx)=>{
            var view=lib.View;
            if(second<0||second>604800)return Results.BadRequest();
            if(!view.Lookup.TryGetValue(id,out var item)||!item.Video)return Results.NotFound();
            var path=view.Sources[item.Root].Resolve(item);
            if(path==null)return Results.NotFound();
            var bytes=await lib.Renderer.SeekFrame(path,second,ctx.RequestAborted);
            return bytes.Length==0?Results.NoContent():Results.Bytes(bytes,"image/jpeg");
        });
        web.MapGet("/img/{id}/{size}", (Func<string, string, HttpContext, Task<IResult>>)async delegate(string id, string size, HttpContext ctx)
		{
			Library.Snapshot view = lib.View;
			if (!view.Lookup.TryGetValue(id, out Item x))
			{
				return Results.NotFound();
			}
			if(size is not ("s" or "l"))return Results.BadRequest();
            byte[] data = lib.Renderer.Read(id, size == "s");
			if (data == null)
			{
				string path = view.Sources[x.Root].Resolve(x);
				if (path == null)
                {
                    var fallback=lib.Renderer.Read(id,size!="s");
                    if(fallback!=null)return Results.Bytes(fallback,"image/jpeg");
                    return Results.NotFound();
                }
                await lib.Renderer.Ensure(x, path, size=="s", ctx.RequestAborted);
				data = lib.Renderer.Read(id, size == "s");
			}
			return (data == null) ? Results.NotFound() : Results.Bytes(data, "image/jpeg");
		});
		web.MapGet("/region/{id}/{x:int}/{y:int}/{w:int}/{h:int}",(Func<string,int,int,int,int,HttpContext,Task<IResult>>)(async (id,x,y,w,h,c)=>{
            if(x<0||y<0||w<1||h<1||w>10000||h>10000||x>10000-w||y>10000-h)return Results.BadRequest();
            var view=lib.View;
            if(!view.Lookup.TryGetValue(id,out var it)||it.Video)return Results.NotFound();
            var path=view.Sources[it.Root].Resolve(it);
            if(path==null)return Results.NotFound();
            return Results.Bytes(await lib.Renderer.Region(path,x,y,w,h,c.RequestAborted),"image/jpeg");
        }));
        web.MapGet("/detail/{id}", (Func<string, HttpContext, Task<IResult>>)async delegate(string id, HttpContext ctx)
		{
			Library.Snapshot view = lib.View;
			if (!view.Lookup.TryGetValue(id, out Item x) || x.Video)
			{
				return Results.NotFound();
			}
			string path = view.Sources[x.Root].Resolve(x);
			return (path == null) ? Results.NotFound() : Results.Bytes(await lib.Renderer.Detail(path, ctx.RequestAborted), "image/jpeg");
		});
		var playlists = new TsPlaylist();
		web.MapGet("/ts/{id}.m3u8", (Func<string, HttpContext, Task<IResult>>)(async (id, ctx) =>
		{
			var view = lib.View;
			if (!view.Lookup.TryGetValue(id, out var video) || !video.Video || !Media.Transport(video.Relative))
				return Results.NotFound();
			string path = view.Sources[video.Root].Resolve(video);
			if (path == null) return Results.NotFound();
			try
			{
				using var linked = System.Threading.CancellationTokenSource.CreateLinkedTokenSource(shutdown.Token, ctx.RequestAborted);
				var list = await playlists.Get(video, path, linked.Token);
				return Results.Text(list, "application/vnd.apple.mpegurl");
			}
			catch (InvalidDataException) { return Results.StatusCode(415); }
		}));
		web.MapPost("/ticket/{id}",(Func<string,HttpContext,IResult>)((id,c)=>{
            if(!lib.View.Lookup.TryGetValue(id,out var item)||!item.Video)return Results.NotFound();
            string route=(c.Request.Query["live"]=="1"?"/watch/":c.Request.Query["copy"]=="1"?"/play/":"/file/")+id;
            long until=DateTimeOffset.UtcNow.AddHours(12).ToUnixTimeSeconds();
            string proof=Sign(route,c.Connection.RemoteIpAddress!,until);
            return Results.Json(new { path=$"{route}?exp={until}&proof={proof}" });
        }));
        web.MapMethods("/file/{id}",new[]{"GET","HEAD"}, (Func<string, IResult>)((string id) => FileResult(id, converted: false)));
		web.MapMethods("/play/{id}",new[]{"GET","HEAD"}, (Func<string, IResult>)((string id) => FileResult(id, converted: true)));
		web.MapMethods("/watch/{id}",new[]{"GET","HEAD"}, (Func<string, HttpContext, IResult>)Watch);
		web.MapPost("/convert/{id}", (Func<string, HttpContext, IResult>)((id, ctx) => ConvertStatus(id, true, ctx.Request.Query["mode"].ToString())));
		web.MapGet("/convert/{id}", (Func<string, HttpContext, IResult>)((id, ctx) => ConvertStatus(id, false, ctx.Request.Query["mode"].ToString())));
		await web.StartAsync();
		Url = web.Services.GetRequiredService<IServer>().Features.Get<IServerAddressesFeature>().Addresses.First();
	}

	// LibVLC opens its own range requests without the Java session cookie.
    readonly byte[] streamKey=RandomNumberGenerator.GetBytes(32);
    string Sign(string path,IPAddress ip,long until)=>Convert.ToHexString(
        HMACSHA256.HashData(streamKey,System.Text.Encoding.UTF8.GetBytes($"{path}|{ip}|{until}")));
    bool ValidStream(HttpRequest req,IPAddress ip){
        if(req.Method!="GET" && req.Method!="HEAD")return false;
        string path=req.Path.Value??"";
        if(!path.StartsWith("/file/",StringComparison.Ordinal)&&!path.StartsWith("/watch/",StringComparison.Ordinal)&&!path.StartsWith("/play/",StringComparison.Ordinal))return false;
        if(!long.TryParse(req.Query["exp"],out long until)||until<DateTimeOffset.UtcNow.ToUnixTimeSeconds())return false;
        return req.Query["proof"].ToString()==Sign(path,ip,until);
    }

    private object Describe(Item x)
	{
		DateTime date = new DateTime(x.Ticks, DateTimeKind.Utc).ToLocalTime();
		return new
		{
			id = x.Id,
            added=x.Added,
			src = x.Root,
			name = Path.GetFileName(x.Relative),
			dir = Path.GetDirectoryName(x.Relative),
			size = x.Size,
			date = date.ToString("yyyy-MM-dd"),
			time = date.ToString("HH:mm"),
			video = x.Video,
			cached = lib.Renderer.HasPreview(x.Id),
			converted = x.Video && (lib.CacheStore.Has(x.Id + ".mp4") || lib.CacheStore.Has(x.Id + ".remux.mp4")),
			remux = x.Video && lib.CacheStore.Has(x.Id + ".remux.mp4") && !lib.CacheStore.Has(x.Id + ".mp4")
		};
	}

	// Filter names at one level before paging. No requests to the underlying disks.
    private IResult Level(FolderIndex.Node node,IQueryCollection q,string revision)
    {
        string term=q["q"].ToString().Trim(), kind=q["kind"].ToString(), sort=q["sort"].ToString();
        if(term.Length>120)return Results.BadRequest();
        bool byDate=sort=="date"||sort=="old";
        bool foldersOnly=term.Length>0 && node.Subfolders.Length>0;
        bool Match(string name)=>term.Length==0 || name.Contains(term,StringComparison.OrdinalIgnoreCase);
        IEnumerable<FolderIndex.Node> dirs=node.Subfolders.Where(d=>d.Matching(kind)>0 && Match(d.Name));
        if(byDate)dirs=sort=="old"?dirs.OrderBy(d=>d.Latest(kind)):dirs.OrderByDescending(d=>d.Latest(kind));
        else if(sort=="reverse")dirs=dirs.Reverse();
        var folders=dirs.ToArray();
        IReadOnlyList<Item> files=byDate?node.Files:node.ByName;
        if(foldersOnly)files=Array.Empty<Item>();
        else if(term.Length>0)files=files.Where(x=>Match(Path.GetFileName(x.Relative))).ToArray();
        bool Include(Item x)=>kind=="video"?x.Video:kind!="photo"||!x.Video;
        int count=term.Length>0?files.Count(Include):kind=="photo"?files.Count-node.VideoCount:kind=="video"?node.VideoCount:files.Count;
        int end=folders.Length+files.Count;
        int i=int.TryParse(q["start"],out int n)?Math.Clamp(n,0,end):0;
        var page=new List<object>();
        var media=new List<object>();
        for(;i<end && page.Count+media.Count<60;i++){
            if(i<folders.Length){
                var d=folders[i];page.Add(new {name=d.Name,added=d.LastAdded,cover=kind=="video"?null:d.Cover,count=d.Matching(kind),latest=d.Latest(kind)});
            }else{
                int j=i-folders.Length;
                var x=files[sort=="old"||sort=="reverse"?files.Count-1-j:j];
                if(Include(x))media.Add(Describe(x));
            }
        }
        return Results.Json(new{scope="level",hasFolders=node.Subfolders.Length>0,folders=page,items=media,
            revision,next=i<end?i:-1,dirCount=folders.Length,fileCount=count,photoCount=kind=="video"||foldersOnly?0:term.Length>0?files.Count(x=>!x.Video):files.Count-node.VideoCount});
    }

    private IResult Browse(IQueryCollection q)
	{
		Library.Snapshot view = lib.View;
		string src = q["src"].ToString(), folder = q["folder"].ToString();
		if (!view.Sources.ContainsKey(src) || folder.Length > 32767)
			return Results.BadRequest();
		var node = view.Folders.Value.Find(src, folder);
		if(q["scope"]=="level") return Level(node,q,view.Revision);
        var dirs = node.Subfolders;
		IReadOnlyList<Item> files = q["sort"] == "date" ? node.Files : node.ByName;
		string kind = q["kind"].ToString();
		int start = int.TryParse(q["start"], out int index) ? Math.Max(index, 0) : 0;
		int i = Math.Min(start, dirs.Length + files.Count);
		var folders = new List<object>();
		var items = new List<object>();
		for (; i < dirs.Length && folders.Count < 60; i++)
			folders.Add(new { name = dirs[i].Name, count = dirs[i].Count });
		for (; i < dirs.Length + files.Count && folders.Count + items.Count < 60; i++)
		{
			Item file = files[i - dirs.Length];
			if ((kind == "photo" && file.Video) || (kind == "video" && !file.Video)) continue;
			items.Add(Describe(file));
		}
		int fileCount = kind switch
		{
			"photo" => files.Count - node.VideoCount,
			"video" => node.VideoCount,
			_ => files.Count
		};
		return Results.Json(new { folders, items, revision = view.Revision,
			next = i < dirs.Length + files.Count ? i : -1, dirCount = dirs.Length, fileCount });
	}

	private IResult List(IQueryCollection q)
	{
		Library.Snapshot view = lib.View;
		string src = q["src"].ToString();
		string text = q["q"].ToString().Trim();
		string kind = q["kind"].ToString();
		string folder = q["folder"].ToString();
		if (text.Length > 120 || src.Length > 40 || folder.Length > 32767)
		{
			return Results.BadRequest();
		}
		int idx;
		int num = (int.TryParse(q["start"], out idx) ? Math.Clamp(idx, 0, view.Items.Length) : 0);
		List<object> page = new List<object>();
		int i;
		for (i = num; i < view.Items.Length; i++)
		{
			if (page.Count >= 60)
			{
				break;
			}
			Item x = view.Items[i];
			if ((!(src != "") || !(x.Root != src)) && (!(folder != "") || x.Relative.StartsWith(folder, StringComparison.OrdinalIgnoreCase)) && (!(kind == "video") || x.Video) && (!(kind == "photo") || !x.Video) && (!(text != "") || x.Relative.Contains(text, StringComparison.OrdinalIgnoreCase)))
			{
				page.Add(Describe(x));
			}
		}
		return Results.Json(new
		{
			items = page,
			revision = view.Revision,
			next = ((i < view.Items.Length) ? i : (-1))
		});
	}

	private IResult FileResult(string id, bool converted)
	{
		Library.Snapshot view = lib.View;
		if (!view.Lookup.TryGetValue(id, out Item x))
		{
			return Results.NotFound();
		}
		if (converted)
		{
			FileStream stream = lib.CacheStore.Open(id + ".mp4") ?? lib.CacheStore.Open(id + ".remux.mp4");
			if (stream != null)
			{
				return Results.Stream((Stream)stream, "video/mp4", (string?)null, (DateTimeOffset?)null, (EntityTagHeaderValue?)null, enableRangeProcessing: true);
			}
			return Results.NotFound();
		}
		string path = view.Sources[x.Root].Resolve(x);
		if (path == null)
		{
			return Results.NotFound();
		}

		string type = Path.GetExtension(path).ToLowerInvariant() switch
		{
			".jpg" or ".jpeg" or ".jfif" => "image/jpeg",
			".webp" => "image/webp",
			".avif" => "image/avif",
			".png" => "image/png",
			".bmp" => "image/bmp",
			".gif" => "image/gif",
			".webm" => "video/webm",
			".avi" or ".divx" => "video/x-msvideo",
            ".wmv" => "video/x-ms-wmv",
            ".mpeg" or ".mpg" or ".vob" => "video/mpeg",
            ".flv" => "video/x-flv",
            ".mov" or ".qt" => "video/quicktime",
			".mkv" => "video/x-matroska",
			".ogv" => "video/ogg",
			".ts" or ".m2ts" or ".mts" => "video/mp2t",
			_ => x.Video ? "video/mp4" : "application/octet-stream"
		};
		return Results.Stream(File.Open(path, FileMode.Open, FileAccess.Read, FileShare.Read), type, enableRangeProcessing: true);
	}

	private IResult Watch(string id, HttpContext ctx)
	{
		if (!lib.View.Lookup.TryGetValue(id, out var item) || !item.Video)
			return Results.NotFound();
		string key = id + (ctx.Request.Query["type"] == "copy" ? ".remux.mp4" : ".mp4");
		if (!lib.CacheStore.Streaming(key)) return FileResult(id, true);
		if(ctx.Request.Method=="HEAD"){
            ctx.Response.ContentType="video/mp4";return Results.Empty;
        }
        // Only the final MP4 supports arbitrary byte ranges.
		return Results.Stream(async body =>
		{
			System.Threading.Interlocked.Increment(ref followers);
			try { await lib.CacheStore.Follow(key, body, ctx.RequestAborted); }
			finally { System.Threading.Interlocked.Decrement(ref followers); }
		}, "video/mp4");
	}

	private readonly System.Threading.CancellationTokenSource shutdown = new();
	private System.Threading.CancellationTokenSource? jobCancel;
	private Task? worker;
	private bool stopping, autoJob;
	private long lastPoll;
	private int followers;

	private async Task ExpireIdle(System.Threading.CancellationTokenSource job){
        while(true){
            await Task.Delay(5000);
            lock(jobGate){
                if(jobCancel!=job||stopping)return;
                if(System.Threading.Volatile.Read(ref followers)==0&&Environment.TickCount64-lastPoll>30000){
                    job.Cancel();return;
                }
            }
        }
    }

    private IResult ConvertStatus(string id, bool start, string mode)
	{
		var view = lib.View;
		if (!view.Lookup.TryGetValue(id, out Item x) || !x.Video)
			return Results.NotFound();
		bool auto = mode == "auto" && Media.Transport(x.Relative);
		lock (jobGate)
		{
			if (stopping) return Results.StatusCode(503);
			if (lib.CacheStore.Has(id + ".mp4"))
				return Results.Json(new { state = "ready", type = "full" });
			jobs.TryGetValue(id, out string state);
			if (state == "busy")
			{
				lastPoll = Environment.TickCount64;
				bool copy = lib.CacheStore.Streaming(id + ".remux.mp4");
				return Results.Json(new { state, type = copy ? "copy" : "full",
					streaming = copy || lib.CacheStore.Streaming(id + ".mp4") });
			}
			if (mode != "full" && lib.CacheStore.Has(id + ".remux.mp4"))
				return Results.Json(new { state = "ready", type = "copy" });
			if (!start)
				return Results.Json(new { state = state ?? "idle" });
			if (jobs.ContainsValue("busy"))
			{
				// A viewer that switched episodes stops polling the old job.
				// Do not preempt a manual conversion or another connected viewer.
				if (autoJob && System.Threading.Volatile.Read(ref followers) == 0 &&
					Environment.TickCount64 - lastPoll > 10000)
					jobCancel?.Cancel();
				return Results.Json(new { state = "waiting" });
			}
			string path = view.Sources[x.Root].Resolve(x);
			if (path == null) return Results.Json(new { state = "请先连接原盘" });
			jobs[id] = "busy";
			autoJob = auto || mode == "full";
			lastPoll = Environment.TickCount64;
			var cancel = jobCancel = System.Threading.CancellationTokenSource.CreateLinkedTokenSource(shutdown.Token);
			if(autoJob)_=ExpireIdle(cancel);
            worker = Task.Run(async () =>
			{
				string? error = null;
				try { await lib.Renderer.ConvertVideo(x, path, auto, cancel.Token); }
				catch (OperationCanceledException) { error = "已停止转换"; }
				catch (InsufficientSpaceException) { error = "缓存盘空间不足，请腾出空间后重试"; }
				catch { error = "转换未完成，请检查视频编码和缓存空间"; }
				finally
				{
					lock (jobGate)
					{
						if (error == null) jobs.Remove(id); else jobs[id] = error;
						jobCancel = null;
						cancel.Dispose();
					}
				}
			});
			return Results.Json(new { state = "busy" });
		}
	}
}
