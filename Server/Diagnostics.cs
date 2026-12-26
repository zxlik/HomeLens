using System;
using System.Diagnostics;
using System.Net.Http.Headers;
using System.Text.Json;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace HomeLens;

internal static class Diagnostics
{
	public static int Run()
	{
		string folder = Path.Combine(Path.GetTempPath(), "HomeLens-check-" + Guid.NewGuid().ToString("N"));
		try
		{
			Directory.CreateDirectory(folder);
			using (Dashboard window = new Dashboard(verify: true)
			{
				ShowInTaskbar = false,
				Opacity = 0.0
			})
			{
				window.Show();
				Application.DoEvents();
				using Bitmap screenshot = new Bitmap(window.Width, window.Height);
				window.DrawToBitmap(screenshot, new Rectangle(0, 0, window.Width, window.Height));
				screenshot.Save(Path.Combine(folder, "dashboard.png"), ImageFormat.Png);
                window.CheckWindowBehavior();
			}
			return Task.Run(() => Test(folder)).GetAwaiter().GetResult();
		}
		catch (Exception ex)
		{
			File.WriteAllText(Path.Combine(folder, "error.txt"), ex.ToString());
			return 1;
		}
	}

	private static async Task<int> Test(string folder)
	{
		string src = Directory.CreateDirectory(Path.Combine(folder, "样本")).FullName;
		using (Bitmap bmp = new Bitmap(64, 64))
		{
			using Graphics g = Graphics.FromImage(bmp);
			g.Clear(Color.BurlyWood);
			bmp.Save(Path.Combine(src, "测试.jpg"), ImageFormat.Jpeg);
		}
		using CancellationTokenSource stop = new CancellationTokenSource(TimeSpan.FromSeconds(60));
		string videoFile = Path.Combine(src, "片段2.mp4");
		var sample = new ProcessStartInfo(Path.Combine(AppContext.BaseDirectory, "tools", "ffmpeg.exe"))
		{
			UseShellExecute = false, CreateNoWindow = true,
			ArgumentList = { "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i",
				"testsrc2=size=320x180:rate=12", "-t", "3", "-c:v", "libx264", videoFile }
		};
		using (var generator = Process.Start(sample))
		{
			await generator.WaitForExitAsync(stop.Token);
			if (generator.ExitCode != 0) throw new IOException("FFmpeg 测试视频生成失败");
		}
		File.Copy(videoFile, Path.Combine(src, "片段10.mp4"));
		var nested = Directory.CreateDirectory(Path.Combine(src, "旅行 & 照片", "杭州")).FullName;
		File.Copy(Path.Combine(src, "测试.jpg"), Path.Combine(nested, "照片10.jpg"));
		File.Copy(Path.Combine(src, "测试.jpg"), Path.Combine(nested, "照片2.jpg"));
		File.Copy(Path.Combine(src, "测试.jpg"), Path.Combine(src, "旅行 & 照片", "封面.jpg"));
		using Cache cache = new Cache(folder);
		Library lib = new Library(cache, folder, stop.Token);
		var sampleSource = Source.Create(src, "sample");
		lib.Add(sampleSource);
		var other = Directory.CreateDirectory(Path.Combine(folder, "第二个来源")).FullName;
		var otherDir = Directory.CreateDirectory(Path.Combine(other, "旅行 & 照片", "杭州")).FullName;
		File.Copy(Path.Combine(src, "测试.jpg"), Path.Combine(otherDir, "独立照片.jpg"));
		await MakeTransport(other, "01.TS", "libx264", "aac", stop.Token);
		await MakeTransport(other, "02.m2ts", "mpeg2video", "mp2", stop.Token);
		foreach(var format in new[]{"mov","avi","mkv","webm","png","webp","tiff","bmp","gif","jp2","avif","heic","psd","tga","jxl"}) {
            var dest=Path.Combine(other,"sample."+format);
            bool movie=format is "mov" or "avi" or "mkv" or "webm";
            var p=new ProcessStartInfo(Path.Combine(AppContext.BaseDirectory,"tools",movie?"ffmpeg.exe":"magick.exe")){UseShellExecute=false,CreateNoWindow=true};
            if(movie){p.ArgumentList.Add("-i");p.ArgumentList.Add(videoFile);}
            else p.ArgumentList.Add(Path.Combine(src,"测试.jpg"));
            p.ArgumentList.Add(dest);
            using var job=Process.Start(p);await job.WaitForExitAsync(stop.Token);
            if(job.ExitCode!=0)File.AppendAllText(Path.Combine(folder,"formats.txt"),"no encoder "+format+"\n");
        }
        var otherSource=Source.Create(other,"second");
        for(int i=1;i<=71;i++){
            var dir=Directory.CreateDirectory(Path.Combine(other,"group"+i)).FullName;
            var copy=Path.Combine(dir,i==2?"movie.mp4":"hidden.jpg");
            File.Copy(i==2?videoFile:Path.Combine(src,"测试.jpg"),copy);
            File.SetLastWriteTimeUtc(copy,new DateTime(2022,1,1).AddDays(i));
        }
        lib.Add(otherSource);
		await lib.Scan();
		Item item = lib.View.Items.Single(x => x.Relative == "测试.jpg");
		Item video = lib.View.Items.Single(x => x.Relative == "片段2.mp4");
		if(cache.Stats.bytes!=0)throw new IOException("扫描写入媒体缓存");
        string secret=Guid.NewGuid().ToString();
        string path=Path.Combine(folder,"check.json");
        Storage.Save(path,PasswordHash.Make(secret));
        GalleryServer server = new GalleryServer(lib, new Endpoint(IPAddress.Loopback, IPAddress.Parse("255.0.0.0"), "test"), Storage.Load<PasswordHash>(path,null));
		await server.Start(0);
		try
		{
			using HttpClient client = new HttpClient(new HttpClientHandler
			{
				UseProxy = false
			})
			{
				BaseAddress = new Uri(server.Url)
			};
			client.DefaultRequestHeaders.Add("X-HomeLens", "1");
			if((await client.PostAsync("/pair", new StringContent(server.Code))).StatusCode!=HttpStatusCode.Unauthorized)throw new IOException("invalid PIN accepted");
            using var paired=await client.PostAsync("/pair?remember=1", new StringContent(secret));
            paired.EnsureSuccessStatusCode();
            async Task<string> PostText(string url){
                using var result=await client.PostAsync(url,new StringContent(""));
                return await result.EnsureSuccessStatusCode().Content.ReadAsStringAsync();
            }
            var key=Convert.FromBase64String(paired.Headers.GetValues("X-HomeLens-Remember").Single());
            var nonce=await PostText("/challenge");
            var proof=nonce+":"+Convert.ToBase64String(System.Security.Cryptography.HMACSHA256.HashData(key,System.Text.Encoding.ASCII.GetBytes(nonce)));
            (await client.PostAsync("/resume",new StringContent(proof))).EnsureSuccessStatusCode();
            if((await client.PostAsync("/resume",new StringContent(proof))).StatusCode!=HttpStatusCode.Unauthorized)
                throw new IOException("challenge reused");
            using var bare=new HttpClient(new HttpClientHandler{UseProxy=false,UseCookies=false}){BaseAddress=client.BaseAddress};
            await CheckFiles(client,sampleSource.Id);
            var firstFrame=await client.GetByteArrayAsync("/frame/"+video.Id+"/0",stop.Token);
            var laterFrame=await client.GetByteArrayAsync("/frame/"+video.Id+"/2",stop.Token);
            if(firstFrame.Length<50||laterFrame.Length<50||firstFrame[0]!=255||laterFrame[1]!=216||firstFrame.SequenceEqual(laterFrame))
                throw new IOException("seek preview");
            if((await client.GetAsync("/frame/"+video.Id+"/-1")).StatusCode!=HttpStatusCode.BadRequest)throw new IOException("negative seek");
            await CheckRange(client,"/file/"+video.Id,stop.Token);
            if(cache.Stats.bytes!=0)throw new IOException("浏览目录或原片直放写入了缓存");
            async Task<JsonElement> Query(string route){
                using var doc=JsonDocument.Parse(await client.GetStringAsync(route));return doc.RootElement.Clone();
            }
            string level="/browse?scope=level&src="+otherSource.Id+"&q=";
            var first=await Query(level+"group");
            var tail=await Query(level+"group&start=60");
            var newest=await Query(level+"group&sort=date");
            var videos=await Query(level+"group&kind=video");
            var hidden=await Query(level+"hidden");
            var leaf=await Query(level+"hidden&folder=group1");
            var reverse=await Query("/episodes/"+video.Id+"?scope=level&sort=reverse");
            if(first.GetProperty("folders")[1].GetProperty("name").GetString()!="group2" ||
               tail.GetProperty("folders").GetArrayLength()!=11 ||
               newest.GetProperty("folders")[0].GetProperty("name").GetString()!="group71" ||
               videos.GetProperty("dirCount").GetInt32()!=1 ||
               hidden.GetProperty("items").GetArrayLength()!=0 ||
               leaf.GetProperty("items").GetArrayLength()!=1 ||
               reverse[1].GetProperty("id").GetString()!=video.Id)throw new IOException("level filter/order failed");
            File.AppendAllText(Path.Combine(folder,"formats.txt"),"PASS level-only search, 71 folders, type, date, natural order, reverse playlist\n");
            var region=await client.GetByteArrayAsync("/region/"+item.Id+"/0/0/5000/2500");
            using(var part=Image.FromStream(new MemoryStream(region)))
                if(part.Width!=32||part.Height!=16)throw new IOException("crop dimensions");
            if((await client.GetAsync("/region/"+item.Id+"/9000/0/5000/5000")).StatusCode!=HttpStatusCode.BadRequest)
                throw new IOException("region bounds");
            if(first.GetProperty("folders")[0].GetProperty("cover").GetString()==null)throw new IOException("cover");
            var batch=await Task.WhenAll(Enumerable.Range(0,4).Select(_=>client.GetByteArrayAsync("/img/"+item.Id+"/s")));
            var cover=await client.GetByteArrayAsync("/img/"+video.Id+"/s");
            long listed=cache.Stats.bytes;
            if(!cache.Has(item.Id+".thumb")||!cache.Has(video.Id+".thumb")||listed!=batch[0].Length+cover.Length)
                throw new IOException("缩略图重复生成或提前生成大图");
            byte[] opened=await client.GetByteArrayAsync("/img/"+item.Id+"/l");
            if(!cache.Has(item.Id+".large")||cache.Stats.bytes!=listed+opened.Length)throw new IOException("大图未按需生成");
            await lib.Scan();
            if(cache.Stats.bytes!=listed+opened.Length)throw new IOException("重复索引产生了额外缓存");
            File.AppendAllText(Path.Combine(folder,"formats.txt"),$"Indexed {lib.View.Items.Length}: 0 B; list + direct range: 0 B; two thumbnails: {listed} B; open photo: +{opened.Length} B; rescan: +0 B.\n");
            string legacy=lib.View.Items.Single(i=>i.Relative=="片段10.mp4").Id;
            using(var pair=new MemoryStream()){
                pair.Write(BitConverter.GetBytes(cover.Length));pair.Write(cover);pair.Write(opened);pair.Position=0;
                await cache.Put(legacy+".pair",pair,stop.Token,pair.Length);
            }
            if(!Enumerable.SequenceEqual(cover,await client.GetByteArrayAsync("/img/"+legacy+"/s"))||
               !Enumerable.SequenceEqual(opened,await client.GetByteArrayAsync("/img/"+legacy+"/l")))throw new IOException("旧预览读取失败");
            foreach(var file in lib.View.Items.Where(i=>i.Relative.StartsWith("sample.")||i.Relative=="01.TS")){
                var thumb=await client.GetAsync("/img/"+file.Id+"/l");
                File.AppendAllText(Path.Combine(folder,"formats.txt"),file.Relative+" "+thumb.StatusCode+"\n");
                if(!file.Video)continue;
                thumb.EnsureSuccessStatusCode();
                var grant=await client.PostAsync("/ticket/"+file.Id,new StringContent(""));
                using var parsed=JsonDocument.Parse(await grant.Content.ReadAsStringAsync());
                string link=parsed.RootElement.GetProperty("path").GetString();
                await CheckRange(bare,link,stop.Token,Path.Combine(other,file.Relative));
                if((await bare.GetAsync(link+"x")).StatusCode!=HttpStatusCode.Unauthorized)throw new IOException("invalid ticket accepted");
                var ff=new ProcessStartInfo(Path.Combine(AppContext.BaseDirectory,"tools","ffmpeg.exe")){
                    UseShellExecute=false,CreateNoWindow=true,ArgumentList={"-nostdin","-ss","1","-i",server.Url+link,"-frames:v","1",Path.Combine(folder,file.Relative+".png")}};
                using var decoder=Process.Start(ff);await decoder.WaitForExitAsync(stop.Token);
                if(decoder.ExitCode!=0||!File.Exists(Path.Combine(folder,file.Relative+".png")))throw new IOException("network decode "+file.Relative);
            }
			await CheckFiles(client, sampleSource.Id);
			bool flag = !(await client.GetStringAsync("/")).Contains("拾景");
			if (!flag)
			{
				flag = !(await client.GetStringAsync("/ui.js")).Contains("folders");
			}
			if (flag)
			{
				throw new IOException("页面资源缺失");
			}
			byte[] data = await client.GetByteArrayAsync("/img/" + item.Id + "/l");
			if (data.Length < 100 || data[0] != byte.MaxValue || data[1] != 216)
			{
				throw new IOException(lib.Status);
			}
			using var episodes = JsonDocument.Parse(await client.GetStringAsync("/episodes/" + video.Id));
			if (episodes.RootElement.GetArrayLength() != 2 ||
				episodes.RootElement[0].GetProperty("id").GetString() != video.Id)
				throw new IOException("视频选集排序异常");
			var poster = await client.GetByteArrayAsync("/img/" + video.Id + "/s");
			if (poster.Length < 100 || poster[0] != 255 || poster[1] != 216)
				throw new IOException("视频封面生成失败");
			await CheckRange(client, "/file/" + video.Id, stop.Token);
			string job = "/convert/" + video.Id;
			using var request = await client.PostAsync(job, new StringContent(""), stop.Token);
			request.EnsureSuccessStatusCode();
			while (true)
			{
				using var progress = JsonDocument.Parse(await client.GetStringAsync(job, stop.Token));
				var state = progress.RootElement.GetProperty("state").GetString();
				if (state == "ready") break;
				if (state != "busy") throw new IOException(state);
				await Task.Delay(200, stop.Token);
			}
			await CheckRange(client, "/play/" + video.Id, stop.Token);
			string ts = lib.View.Items.Single(x => x.Relative == "01.TS").Id;
			string m2ts = lib.View.Items.Single(x => x.Relative == "02.m2ts").Id;
			await CheckOriginal(client, ts, Path.Combine(other, "01.TS"), stop.Token);
			await CheckTransport(client, ts, "auto", "copy", stop.Token);
			await CheckTransport(client, m2ts, "auto", "full", stop.Token);
			await CheckTransport(client, ts, "full", "full", stop.Token);
            using var live=JsonDocument.Parse(await (await client.PostAsync("/ticket/"+ts+"?live=1",new StringContent(""))).Content.ReadAsStringAsync());
            await CheckRange(bare,live.RootElement.GetProperty("path").GetString(),stop.Token);
            // Watchers are intentionally not installed yet: reproduce a missed import.
            async Task RefreshDisk(string srcId){
                string route="/refresh?src="+srcId;
                using var response=await client.PostAsync(route,new StringContent(""),stop.Token);
                response.EnsureSuccessStatusCode();
                while(true){
                    using var progress=JsonDocument.Parse(await client.GetStringAsync(route,stop.Token));
                    if(!progress.RootElement.GetProperty("busy").GetBoolean())break;
                    await Task.Delay(50,stop.Token);
                }
            }
            string imported=Directory.CreateDirectory(Path.Combine(src,"newalbum")).FullName;
            string importedFile=Path.Combine(imported,"new.jpg");
            File.Copy(Path.Combine(src,"测试.jpg"),importedFile);
            if(lib.View.Items.Any(x=>x.Relative.EndsWith("new.jpg")))throw new IOException("test not isolated");
            await RefreshDisk(sampleSource.Id);
            var updated=await Query("/browse?scope=level&src="+sampleSource.Id+"&folder=newalbum");
            if(updated.GetProperty("items").GetArrayLength()!=1)throw new IOException("manual refresh missed import");
            using(var imports=JsonDocument.Parse(await client.GetStringAsync("/recent",stop.Token)))
                if(!imports.RootElement.EnumerateArray().Any(x=>x.GetProperty("name").GetString()=="new.jpg"&&x.GetProperty("added").GetInt64()>0))
                    throw new IOException("missing recent import");
            long firstImport=updated.GetProperty("items")[0].GetProperty("added").GetInt64();
            File.SetLastWriteTimeUtc(importedFile,DateTime.UtcNow.AddYears(-5));
            await RefreshDisk(sampleSource.Id);
            if(lib.View.Items.Single(x=>x.Relative.EndsWith("new.jpg")).Added!=firstImport)throw new IOException("import time changed");
            File.Delete(importedFile);
            await RefreshDisk("");
            if(lib.View.Items.Any(x=>x.Relative.EndsWith("new.jpg")))throw new IOException("global refresh missed delete");
            File.AppendAllText(Path.Combine(folder,"formats.txt"),"PASS manual refresh after missed nested folder import and deletion\n");
            lib.Observe();await lib.Finished;
            var added=Path.Combine(src,"incremental.jpg");
            File.Copy(Path.Combine(src,"测试.jpg"),added);
            async Task WaitChange(bool expected){
                for(int i=0;i<20;i++){
                    await Task.Delay(200);await lib.Finished;
                    if(lib.View.Items.Any(x=>x.Relative=="incremental.jpg")==expected)return;
                }
                throw new IOException("watcher");
            }
            await WaitChange(true); File.Delete(added); await WaitChange(false);
            File.AppendAllText(Path.Combine(folder,"formats.txt"),"PASS region dimensions and bounds, folder cover, signed watch, incremental add/delete\n");
            stop.Cancel();
		}
		finally
		{
			await server.Stop();
		}
		var restart=new GalleryServer(lib,new Endpoint(IPAddress.Loopback,IPAddress.Parse("255.0.0.0"),"test"),Storage.Load<PasswordHash>(path,null));
        await restart.Start(0);
        try{
            using var again=new HttpClient(new HttpClientHandler{UseProxy=false}){BaseAddress=new Uri(restart.Url)};
            again.DefaultRequestHeaders.Add("X-HomeLens","1");
            (await again.PostAsync("/pair",new StringContent(secret))).EnsureSuccessStatusCode();
            (await again.GetAsync("/info")).EnsureSuccessStatusCode();
        }finally{await restart.Stop();}
        File.WriteAllText(Path.Combine(folder, "verified.txt"), "Passed: hide and restore, desktop, password restart, pairing,  folders, search, JPEG, episodes, MP4, byte-exact TS playlist, TS/H.264 fast path, MPEG-2 TS encode, full fallback, cache reuse, progressive bytes and MP4 ranges.");
		return 0;
	}

	private static async Task CheckOriginal(HttpClient client, string id, string input, CancellationToken ct)
	{
		var list = await client.GetStringAsync("/ts/" + id + ".m3u8", ct);
		var lines = list.Split('\n');
		var original = await File.ReadAllBytesAsync(input, ct);
		long offset = 0;
		int segments = 0;
		for (int i = 0; i < lines.Length; i++)
		{
			const string prefix = "#EXT-X-BYTERANGE:";
			if (!lines[i].StartsWith(prefix)) continue;
			var range = lines[i][prefix.Length..].Split('@');
			int length = int.Parse(range[0]);
			if (long.Parse(range[1]) != offset || lines[i+1] != "/file/" + id)
				throw new IOException("TS 分段索引不连续");
			using var req = new HttpRequestMessage(HttpMethod.Get, lines[i+1]);
			req.Headers.Range = new RangeHeaderValue(offset, offset+length-1);
			using var res = await client.SendAsync(req, ct);
			var bytes = await res.Content.ReadAsByteArrayAsync(ct);
			if (res.StatusCode != HttpStatusCode.PartialContent ||
				!original.AsSpan((int)offset, length).SequenceEqual(bytes))
				throw new IOException("TS 分段内容与原文件不一致");
			offset += length;
			segments++;
		}
		if (offset != original.Length || segments < 2) throw new IOException("TS 分段缺失");
	}

	private static async Task MakeTransport(string dir, string name, string video, string audio, CancellationToken ct)
	{
		var info = new ProcessStartInfo(Path.Combine(AppContext.BaseDirectory, "tools", "ffmpeg.exe"))
		{
			UseShellExecute = false, CreateNoWindow = true,
			ArgumentList = { "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i",
				"testsrc2=size=640x360:rate=24", "-f", "lavfi", "-i", "sine=frequency=440",
				"-t", "6", "-c:v", video, "-g", "24", "-c:a", audio, "-f", "mpegts", Path.Combine(dir, name) }
		};
		using var p = Process.Start(info);
		await p.WaitForExitAsync(ct);
		if (p.ExitCode != 0) throw new IOException("TS 样片生成失败");
	}

	private static async Task CheckTransport(HttpClient client, string id, string mode, string expected, CancellationToken ct)
	{
		string route = "/convert/" + id + "?mode=" + mode;
		using var req = await client.PostAsync(route, new StringContent(""), ct);
		req.EnsureSuccessStatusCode();
		Task<byte[]>? streaming = null;
		while (true)
		{
			using var doc = JsonDocument.Parse(await client.GetStringAsync(route, ct));
			var json = doc.RootElement;
			var state = json.GetProperty("state").GetString();
			if (state == "ready")
			{
				if (json.GetProperty("type").GetString() != expected)
					throw new IOException("TS 处理方式异常 " + json.ToString());
				break;
			}
			if (state != "busy") throw new IOException(state);
			if (json.GetProperty("streaming").GetBoolean())
				{
                    if(expected=="full"&&streaming==null){
                        using var grant=JsonDocument.Parse(await (await client.PostAsync("/ticket/"+id+"?live=1",new StringContent(""))).Content.ReadAsStringAsync());
                        streaming=client.GetByteArrayAsync(grant.RootElement.GetProperty("path").GetString(),ct);
                    }else streaming ??= client.GetByteArrayAsync("/watch/" + id + "?type=" + expected, ct);
                }
			await Task.Delay(30, ct);
		}
		if (streaming != null)
		{
			byte[] content = await streaming;
			var stored = await client.GetByteArrayAsync("/play/" + id, ct);
			if (!content.SequenceEqual(stored)) throw new IOException("边转边播数据不完整");
		}
		await CheckRange(client, "/play/" + id, ct);
		using var repeat = await client.PostAsync(route, new StringContent(""), ct);
		using var reply = JsonDocument.Parse(await repeat.Content.ReadAsStringAsync(ct));
		if (reply.RootElement.GetProperty("state").GetString() != "ready")
			throw new IOException("兼容缓存未复用");
	}

	private static async Task CheckFiles(HttpClient client, string source)
	{
		async Task<JsonElement> Get(string route)
		{
			using var doc = JsonDocument.Parse(await client.GetStringAsync(route));
			return doc.RootElement.Clone();
		}
		var info = await Get("/info");
		var sources = info.GetProperty("roots").EnumerateArray().ToArray();
		var root = sources.Single(s => s.GetProperty("id").GetString() == source);
		if (sources.Length != 2 || root.GetProperty("count").GetInt32() != 6)
			throw new IOException("共享目录统计错误");
		string prefix = "/browse?src=" + source + "&folder=";
		var first = await Get(prefix);
		if (first.GetProperty("folders").GetArrayLength() != 1 ||
			first.GetProperty("folders")[0].GetProperty("count").GetInt32() != 3 ||
			first.GetProperty("items").GetArrayLength() != 3)
			throw new IOException("当前层级与子目录未隔离");
		var second = await Get(prefix + Uri.EscapeDataString("旅行 & 照片\\"));
		if (second.GetProperty("folders")[0].GetProperty("name").GetString() != "杭州" ||
			second.GetProperty("items").GetArrayLength() != 1)
			throw new IOException("子目录异常");
		string leaf = prefix + Uri.EscapeDataString("旅行 & 照片\\杭州\\");
		var last = await Get(leaf);
		var part = await Get(leaf + "&start=1");
		var videos = await Get(prefix + "&kind=video");
		var search = await Get("/items?q=" + Uri.EscapeDataString("杭州"));
		if (last.GetProperty("items").GetArrayLength() != 2 ||
			last.GetProperty("items")[0].GetProperty("name").GetString() != "照片2.jpg" ||
			part.GetProperty("items")[0].GetProperty("name").GetString() != "照片10.jpg" ||
			videos.GetProperty("items").GetArrayLength() != 2 ||
			videos.GetProperty("fileCount").GetInt32() != 2 ||
			search.GetProperty("items").GetArrayLength() != 3)
			throw new IOException("自然排序、翻页、筛选或搜索异常");
	}

	private static async Task CheckRange(HttpClient client, string route, CancellationToken stop,string original=null)
	{
		using var req = new HttpRequestMessage(HttpMethod.Get, route);
		req.Headers.Range = new RangeHeaderValue(0, 63);
		using var response = await client.SendAsync(req, stop);
		var bytes = await response.Content.ReadAsByteArrayAsync(stop);
		if (response.StatusCode != HttpStatusCode.PartialContent || bytes.Length != 64 ||
			(original==null ? !bytes.AsSpan(4, 4).SequenceEqual("ftyp"u8) : !bytes.SequenceEqual(File.ReadAllBytes(original).Take(64))))
			throw new IOException("视频分段读取失败");
	}
}
