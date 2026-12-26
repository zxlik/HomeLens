using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Text.RegularExpressions;

namespace HomeLens;

public sealed class Media(Cache cache, CancellationToken stop)
{
	public static readonly HashSet<string> Photos = new HashSet<string>(".jpg .jpeg .jfif .tiff .tif .bmp .gif .png .webp .avif .heic .heif .hif .dng .cr2 .cr3 .arw .nef .raf .orf .rw2 .pef .raw .nrw .srw .3fr .psd .jxl .jpe .jif .jp2 .j2k .jpf .jpx .tga .ico .pcx .ppm .pgm .pbm .pnm .exr .hdr .dds .qoi .wbmp .apng .sr2 .srf .rwl .mrw .kdc .erf .mos .mef .iiq .x3f .crw .dcr .rw1 .fff .arq".Split(' '), StringComparer.OrdinalIgnoreCase);

	public static readonly HashSet<string> Videos = new HashSet<string>(".mp4 .m4v .mov .webm .mkv .avi .ts .mts .m2ts .mpg .mpeg .wmv .flv .3gp .m2v .vob .rm .rmvb .ogv .qt .mxf .asf .divx .3g2 .3gpp .f4v .m2t .mpe .m1v .mod .tod .mjpeg .mj2 .dv .y4m .wtv .mjpg .m2p .mpv .trp .h264 .h265 .hevc .av1 .ivf".Split(' '), StringComparer.OrdinalIgnoreCase);

	private readonly string magick = Find("magick");

	private readonly string ffmpeg = Find("ffmpeg");

	private readonly SemaphoreSlim slots = new SemaphoreSlim(2);

	private readonly SemaphoreSlim[] stripes = (from _ in Enumerable.Range(0, 64)
		select new SemaphoreSlim(1)).ToArray();

	private readonly SemaphoreSlim transcode = new SemaphoreSlim(1);

	private const string Scale = "scale=w='min(1920,iw)':h='min(1080,ih)':force_original_aspect_ratio=decrease,pad=ceil(iw/2)*2:ceil(ih/2)*2";

	private static string Find(string name)
	{
		string file = Path.Combine(AppContext.BaseDirectory, "tools", name + ".exe");
		if (File.Exists(file))
		{
			return file;
		}
		throw new FileNotFoundException("缺少 tools 目录下的 " + name + ".exe，请完整解压 Windows 安装包。");
	}

	private static async Task Run(string exe, string[] args, CancellationToken ct, int timeout, Func<Stream, CancellationToken, Func<Task>, Task> consume)
	{
		CancellationTokenSource deadline = CancellationTokenSource.CreateLinkedTokenSource(ct);
		Process p;
		try
		{
			deadline.CancelAfter(TimeSpan.FromSeconds(timeout));
			ProcessStartInfo start = new ProcessStartInfo(exe)
			{
				UseShellExecute = false,
				RedirectStandardOutput = true,
				RedirectStandardError = true,
				CreateNoWindow = true
			};
			foreach (string arg in args)
			{
				start.ArgumentList.Add(arg);
			}
			p = Process.Start(start) ?? throw new IOException("无法启动解码器");
			try
			{
				using (deadline.Token.Register(Kill))
				{
					try
					{
						Task error = p.StandardError.BaseStream.CopyToAsync(Stream.Null);
						await consume(p.StandardOutput.BaseStream, deadline.Token, Verify);
						async Task Verify()
						{
							await p.WaitForExitAsync(deadline.Token);
							await error;
							if (p.ExitCode != 0)
							{
								throw new IOException("媒体格式或编码无法解析");
							}
						}
					}
					finally
					{
						Kill();
					}
				}
			}
			finally
			{
				if (p != null)
				{
					((IDisposable)p).Dispose();
				}
			}
		}
		finally
		{
			if (deadline != null)
			{
				((IDisposable)deadline).Dispose();
			}
		}
		void Kill()
		{
			try
			{
				if (!p.HasExited)
				{
					p.Kill(entireProcessTree: true);
				}
			}
			catch
			{
			}
		}
	}

	private static async Task<byte[]> Capture(string exe, string[] args, CancellationToken ct)
	{
		MemoryStream buf = new MemoryStream();
		try
		{
			await Run(exe, args, ct, 180, async delegate(Stream stream, CancellationToken c, Func<Task> verify)
			{
				await stream.CopyToAsync(buf, c);
				await verify();
			});
			if (buf.Length == 0L)
			{
				throw new IOException("无法提取画面");
			}
			return buf.ToArray();
		}
		finally
		{
			if (buf != null)
			{
				((IDisposable)buf).Dispose();
			}
		}
	}

	private static string[] Input(string file)
	{
		return new string[11]
		{
			"-v", "error", "-nostdin", "-protocol_whitelist", "file,pipe", "-format_whitelist", "mov,matroska,webm,avi,mpegts,mpeg,mpegvideo,mxf,mjpeg,dv,wtv,yuv4mpegpipe,h264,hevc,av1,ivf,flv,asf,rm,ogg,image2,jpeg_pipe,png_pipe,tiff_pipe,webp_pipe,gif,bmp_pipe,heif", "-threads", "2", "-i",
			file
		};
	}

	private readonly SemaphoreSlim frameSlot=new(1,1);
    internal async Task<byte[]> SeekFrame(string path,int second,CancellationToken ct)
    {
        if(!frameSlot.Wait(0))return Array.Empty<byte>();
        try{
            using var timeout=CancellationTokenSource.CreateLinkedTokenSource(ct,stop);
            timeout.CancelAfter(TimeSpan.FromSeconds(5));
            string[] args=["-ss",second.ToString(System.Globalization.CultureInfo.InvariantCulture),..Input(path),
                "-map","0:v:0","-frames:v","1","-vf","scale=320:180:force_original_aspect_ratio=decrease",
                "-q:v","5","-c:v","mjpeg","-f","image2pipe","pipe:1"];
            return await Capture(ffmpeg,args,timeout.Token);
        }finally{frameSlot.Release();}
    }

    private async Task<byte[]> Frame(string file, CancellationToken ct, int bound = 1920)
	{
		string exe = ffmpeg;
		string[] array = Input(file);
		int num = 0;
		string[] array2 = new string[13 + array.Length];
		ReadOnlySpan<string> readOnlySpan = new ReadOnlySpan<string>(array);
		readOnlySpan.CopyTo(new Span<string>(array2).Slice(num, readOnlySpan.Length));
		num += readOnlySpan.Length;
		array2[num] = "-map";
		num++;
		array2[num] = "0:v:0";
		num++;
		array2[num] = "-vframes";
		num++;
		array2[num] = "1";
		num++;
		array2[num] = "-vf";
		num++;
		array2[num] = $"scale=w='min({bound},iw)':h='min({bound},ih)':force_original_aspect_ratio=decrease";
		num++;
		array2[num] = "-q:v";
		num++;
		array2[num] = "3";
		num++;
		array2[num] = "-c:v";
		num++;
		array2[num] = "mjpeg";
		num++;
		array2[num] = "-f";
		num++;
		array2[num] = "image2pipe";
		num++;
		array2[num] = "pipe:1";
		return await Capture(exe, array2, ct);
	}

	public async Task<byte[]> Detail(string file, CancellationToken ct)
	{
		using CancellationTokenSource combined = CancellationTokenSource.CreateLinkedTokenSource(ct, stop);
		await slots.WaitAsync(combined.Token);
		try
		{
			return await Picture(file, combined.Token, 5120);
		}
		finally
		{
			slots.Release();
		}
	}

	public async Task<byte[]> Region(string path,int x,int y,int w,int h,CancellationToken token){
        using var combined=CancellationTokenSource.CreateLinkedTokenSource(stop,token);
        var ct=combined.Token;
        await slots.WaitAsync(ct);
        try{
            string crop=$"%[fx:ceil(w*{w}/10000)]x%[fx:ceil(h*{h}/10000)]+%[fx:floor(w*{x}/10000)]+%[fx:floor(h*{y}/10000)]";
            return await Capture(magick,["-limit","thread","2","-limit","memory","768MiB",
                "-limit","map","1GiB","-limit","disk","3GiB",path+"[0]","-auto-orient","+repage",
                "-crop",crop,"+repage","-thumbnail","2560x2560>","-background","#181b20","-alpha","remove",
                "-colorspace","sRGB","-strip","-quality","92","jpg:-"],ct);
        }finally{slots.Release();}
    }

    private async Task<byte[]> Picture(string file, CancellationToken ct, int max = 2560)
	{
		try
		{
			return await Capture(magick, new string[28]
			{
				"-limit",
				"thread",
				"2",
				"-limit",
				"memory",
				"768MiB",
				"-limit",
				"map",
				"1GiB",
				"-limit",
				"disk",
				"3GiB",
				"-define",
				$"jpeg:size={max}x{max}",
				file + "[0]",
				"-auto-orient",
				"-thumbnail",
				$"{max}x{max}>",
				"-background",
				"#181b20",
				"-alpha",
				"remove",
				"-colorspace",
				"sRGB",
				"-strip",
				"-quality",
				"86",
				"jpg:-"
			}, ct);
		}
		catch (IOException)
		{
			return await Frame(file, ct, Math.Min(1920,max));
		}
	}

    // A list request must never build the viewer-size preview or a video copy.
    private static string Key(string id,bool small) => id+(small?".thumb":".large");
    public bool HasPreview(string id) => cache.Has(id+".pair") || cache.Has(Key(id,false));

    public async Task Ensure(Item item, string file, bool small, CancellationToken aborted)
    {
        using var linked = CancellationTokenSource.CreateLinkedTokenSource(stop, aborted);
        var ct = linked.Token;
        var key = Key(item.Id,small);
        var sem = stripes[(item.Id.GetHashCode() & int.MaxValue) % stripes.Length];
        await sem.WaitAsync(ct);
        try
        {
            if(cache.Has(key) || cache.Has(item.Id+".pair"))return;
            await slots.WaitAsync(ct);
            try
            {
                byte[] data = item.Video
                    ? await Frame(file,ct,small ? 416 : 1920)
                    : await Picture(file,ct,small ? 416 : 2560);
                ct.ThrowIfCancellationRequested();
                using var input = new MemoryStream(data,false);
                await cache.Put(key,input,ct,input.Length);
            }
            finally { slots.Release(); }
        }
        finally { sem.Release(); }
    }

    public byte[]? Read(string id,bool small)
    {
        using(var single=cache.Open(Key(id,small)))
        {
            if(single!=null){
                if(single.Length is <=0 or >33554432)throw new InvalidDataException();
                var data=new byte[(int)single.Length];
                single.ReadExactly(data);
                return data;
            }
        }
        // Keep the combined previews created by 1.4.3 / 2.0 readable in place.
		using FileStream stream = cache.Open(id + ".pair");
		if (stream == null)
		{
			return null;
		}
		using BinaryReader reader = new BinaryReader(stream);
		int n = reader.ReadInt32();
		if (n <= 0 || n > stream.Length - 4 || stream.Length > 33554432)
		{
			throw new InvalidDataException();
		}
		if (small)
		{
			return reader.ReadBytes(n);
		}
		stream.Seek(n, SeekOrigin.Current);
		return reader.ReadBytes((int)(stream.Length - stream.Position));
	}

	public static bool Transport(string file) =>
		Path.GetExtension(file).ToLowerInvariant() is ".ts" or ".mts" or ".m2ts";

	// Only copy formats commonly decoded by Android. If the bundled FFmpeg
	// cannot identify the stream unambiguously, use the H.264 encoder.
	private async Task<bool> CanCopyVideo(string file, CancellationToken ct)
	{
		using var deadline = CancellationTokenSource.CreateLinkedTokenSource(ct);
		deadline.CancelAfter(TimeSpan.FromSeconds(12));
		var start = new ProcessStartInfo(ffmpeg)
		{
			UseShellExecute = false, CreateNoWindow = true, RedirectStandardError = true
		};
		string[] args = [..Input(file), "-hide_banner", "-v", "info", "-map", "0:v:0",
			"-frames:v", "0", "-c:v", "copy", "-f", "null", "-"];
		foreach (var arg in args) start.ArgumentList.Add(arg);
		using var p = Process.Start(start) ?? throw new IOException("无法读取视频信息");
		using var cancel = deadline.Token.Register(() => { try { p.Kill(); } catch { } });
		var log = await p.StandardError.ReadToEndAsync();
		await p.WaitForExitAsync(ct);
		if (p.ExitCode != 0) return false;
		var stream = Regex.Match(log, @"(?m)^\s*Stream #0:0: Video: h264 \((?:Constrained Baseline|Baseline|Main|High)\)[^\r\n]*?, yuv420p(?:\(progressive\))?, (\d{1,5})x(\d{1,5})\b");
		return stream.Success && int.Parse(stream.Groups[1].Value) <= 1920
			&& int.Parse(stream.Groups[2].Value) <= 1080;
	}

	public async Task ConvertVideo(Item item, string file, bool automatic, CancellationToken service)
	{
		using var linked = CancellationTokenSource.CreateLinkedTokenSource(stop, service);
		var ct = linked.Token;
		if (!(await transcode.WaitAsync(0, ct)))
		{
			throw new IOException("已有视频正在转换，请稍后再试");
		}
		try
		{
			if (!cache.Has(item.Id + ".mp4"))
			{
				if (automatic && Transport(file) && await CanCopyVideo(file, ct))
				{
					try { await Encode(true); return; }
					catch (IOException ex) when (ex is not InsufficientSpaceException && !ct.IsCancellationRequested)
					{
						// Broken TS timestamps or extradata can prevent a lossless remux.
					}
				}
				await Encode(false);
			}
		}
		finally
		{
			transcode.Release();
		}

		async Task Encode(bool copy)
		{
			string key = item.Id + (copy ? ".remux.mp4" : ".mp4");
			string[] codec = copy ? ["-c:v", "copy"] :
				["-vf", Scale, "-c:v", "libx264", "-threads", "3", "-crf", "23",
				 "-preset", "veryfast", "-pix_fmt", "yuv420p", "-g", "48"];
			string[] args = [..Input(file), "-map", "0:v:0", "-map", "0:a:0?", ..codec,
				"-c:a", "aac", "-ac", "2", "-b:a", "128k", "-ar", "48000",
				"-movflags", "+frag_keyframe+empty_moov+default_base_moof",
				"-frag_duration", "2000000", "-f", "mp4", "pipe:1"];
			await Run(ffmpeg, args, ct, 21600, (s, c, check) => cache.Put(key, s, c, null, check));
		}
	}
}
