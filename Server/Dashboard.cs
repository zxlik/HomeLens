using System;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.VisualBasic;

namespace HomeLens;

internal sealed partial class Dashboard : Form
{
	private readonly Color ink = Color.FromArgb(24, 46, 43);

	private readonly Color green = Color.FromArgb(16, 105, 86);

	private readonly Color mist = Color.FromArgb(232, 242, 237);

	private readonly CancellationTokenSource cancel = new CancellationTokenSource();

	private readonly string pref = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "HomeLens", "location.json");

	private readonly System.Windows.Forms.Timer pulse = new System.Windows.Forms.Timer
	{
		Interval = 1200
	};

	private readonly ComboBox network = new ComboBox
	{
		DropDownStyle = ComboBoxStyle.DropDownList
	};

	private readonly ListBox sources = new ListBox
	{
		IntegralHeight = false,
		BorderStyle = BorderStyle.None,
		ItemHeight = 32,
		HorizontalScrollbar = true
	};

	private readonly Label location = new Label();

	private readonly Label status = new Label();

	private readonly Label addr = new Label();

	private readonly Label pin = new Label();

	private readonly Label quota = new Label();

	private readonly ProgressBar meter = new ProgressBar
	{
		Maximum = 1000
	};

	private readonly Button add = new Button();

	private readonly Button remove = new Button();

	private readonly Button choose = new Button();

	private readonly Button sync = new Button();

	private readonly Button power = new Button();

	private Library? lib;

	private Cache? cache;

	private GalleryServer? server;

	private bool closing;

	private bool devicesChanged;
    protected override void WndProc(ref Message m){
        base.WndProc(ref m);
        if(m.Msg==0x219 && (m.WParam.ToInt64()==0x8000||m.WParam.ToInt64()==0x8004))devicesChanged=true;
    }

	private bool checking;

	public Dashboard(bool verify = false, bool hidden = false)
	{
		Dashboard dashboard = this;
		SuspendLayout();
		Text = "拾景  ·  共享文件夹 2.3.0";
		base.AutoScaleDimensions = new SizeF(96f, 96f);
		base.AutoScaleMode = AutoScaleMode.Dpi;
		Font = new Font("Microsoft YaHei UI", 10f);
		BackColor = Color.FromArgb(247, 249, 247);
		ForeColor = ink;
		base.ClientSize = new Size(826, 682);
		AutoScroll = true;
		base.StartPosition = FormStartPosition.CenterScreen;
		base.FormBorderStyle = FormBorderStyle.FixedSingle;
		base.MaximizeBox = false;
		base.Icon = System.Drawing.Icon.ExtractAssociatedIcon(Application.ExecutablePath);
		Title("拾景", 32, 22, 140, 21);
		Place(new Label
		{
			ForeColor = green
		}, 124, 27, 340, 34, "共享文件夹   /   电脑端 2.3.0");
		Title("手机连接", 32, 82, 166);
		Place(network, 182, 88, 408, 34);
		Btn(power, "开启局域网", 606, 83, 188, Toggle, vivid: true);
		Place(addr, 32, 134, 530, 40, "开启后在手机输入电脑地址");
		addr.Font = new Font("Segoe UI", 14f, FontStyle.Bold);
		Place(pin, 563, 134, 231, 40, "未开启");
		pin.TextAlign = ContentAlignment.MiddleRight;
		pin.Font = new Font(Font.FontFamily, 14f, FontStyle.Bold);
		pin.ForeColor = green;
		Place(new Label(), 32, 178, 766, 28, "仅在可信家庭网络中开启。手机连同一路由器，输入地址和密码。关闭窗口将收至托盘。");
		Title("媒体文件夹", 32, 228, 160);
		Btn(add, "添加文件夹", 372, 229, 146, AddFolder, vivid: true);
		Btn(remove, "移出列表", 530, 229, 126, RemoveFolder);
		Btn(sync, "重新扫描", 668, 229, 126, delegate
		{
			if(dashboard.lib!=null)_=dashboard.lib.Refresh("");
		});
		Place(sources, 32, 284, 762, 145);
		Place(status, 32, 438, 762, 32, "请先选择缓存位置，原图和原视频保留在原处。");
		Title("预览缓存", 32, 487, 152);
		Place(location, 167, 488, 458, 39, "尚未选择");
		Btn(choose, "选择缓存位置", 634, 487, 160, PickFolder);
		Place(meter, 32, 545, 762, 10);
		Place(quota, 32, 565, 762, 34, "0 GB  /  200 GB");
		Place(new Label
		{
			ForeColor = green
		}, 32, 610, 762, 46, "浏览时生成小图，点开照片才生成大预览。缓存超过 200 GB 时优先清理最早的文件。");
		add.Enabled = (remove.Enabled = (sync.Enabled = (power.Enabled = false)));
		Btn(password,"设置固定密码",470,24,144,ChangePassword);
        Place(startup,629,30,178,32,"登录后自动共享");
        if(!verify) Setup(hidden);
        ResumeLayout(performLayout: false);
		base.Load += delegate
		{
			Rectangle workingArea = Screen.FromControl(dashboard).WorkingArea;
			if (workingArea.Height < dashboard.Height || workingArea.Width < dashboard.Width)
			{
				dashboard.Size = new Size(Math.Min(dashboard.Width, workingArea.Width - 10), Math.Min(dashboard.Height, workingArea.Height - 10));
				dashboard.CenterToScreen();
			}
		};
		base.Shown += async delegate
		{
			if (verify)
			{
				return;
			}
			if(background) Hide();
			foreach (Endpoint ep in Endpoint.Networks())
			{
				dashboard.network.Items.Add(ep);
			}
			if (dashboard.network.Items.Count > 0)
			{
				dashboard.network.SelectedIndex = 0;
			}
			else
			{
				dashboard.network.Text = "未找到家庭网络";
			}
			try
			{
				string dir = Storage.Load(dashboard.pref, "");
				if (Directory.Exists(dir))
				{
					await dashboard.LoadLibrary(dir);
                    if(background)AutoShare();
                }else if(background){RestoreWindow();
				}
			}
			catch (Exception ex)
			{
				RestoreWindow(); MessageBox.Show(ex.Message, "无法打开上次的缓存位置");
			}
		};
		pulse.Tick += async delegate
		{
			if (dashboard.lib != null && dashboard.cache != null)
			{
				(long, long) st = dashboard.cache.Stats;
				dashboard.status.Text = dashboard.lib.Status;
				dashboard.quota.Text = $"{(double)st.Item1 / 1000000000.0:N3} GB  /  200 GB      本次已清理 {st.Item2:N0} 份缓存";
				dashboard.meter.Value = (int)Math.Min(1000L, st.Item1 * 1000 / 200000000000L);

                if (dashboard.devicesChanged && !dashboard.checking)
				{
					dashboard.devicesChanged=false;
                    dashboard.checking = true;
					try
					{
						await Task.Run((Func<bool>)dashboard.lib.Mount);
                        if (!dashboard.cancel.IsCancellationRequested)
						{
							dashboard.RefreshList();
							dashboard.lib.UpdateWatches();
						}
					}
					catch (IOException)
					{
					}
					finally
					{
						dashboard.checking = false;
					}
				}
			}
		};
		base.FormClosing += async delegate(object? _, FormClosingEventArgs e)
		{
			if(!exiting && e.CloseReason==CloseReason.UserClosing){
                e.Cancel=true; Hide(); ShowInTaskbar=false; return;
            }
            if (!dashboard.closing)
			{
				e.Cancel = true;
				if (dashboard.Enabled)
				{
					dashboard.Enabled = false;
					dashboard.pulse.Stop();
					dashboard.cancel.Cancel();
					try
					{
						if (dashboard.server != null)
						{
							await dashboard.server.Stop();
						}
						if (dashboard.lib != null)
						{
							await dashboard.lib.Finished.WaitAsync(TimeSpan.FromSeconds(8L));
						}
					}
					catch
					{
					}
					finally
					{
						dashboard.cache?.Dispose();
						dashboard.closing = true;
						dashboard.BeginInvoke(dashboard.Close);
					}
				}
			}
		};
		void Btn(Button b, string s, int x, int y, int w, EventHandler e, bool vivid = false)
		{
			b.FlatStyle = FlatStyle.Flat;
			b.FlatAppearance.BorderSize = 0;
			b.Cursor = Cursors.Hand;
			b.BackColor = (vivid ? dashboard.green : dashboard.mist);
			b.ForeColor = (vivid ? Color.White : dashboard.green);
			Place(b, x, y, w, 38, s);
			b.Click += e;
		}
		void Place(Control c, int x, int y, int w, int h, string text = "")
		{
			c.Text = text;
			c.SetBounds(x, y, w, h);
			if (c is Label a)
			{
				a.TextAlign = ContentAlignment.MiddleLeft;
				a.AutoEllipsis = true;
			}
			dashboard.Controls.Add(c);
		}
		void Title(string s, int x, int y, int w, int pt = 12)
		{
			Place(new Label
			{
				Font = new Font(dashboard.Font.FontFamily, pt, FontStyle.Bold)
			}, x, y, w, 40, s);
		}
	}

	private void RefreshList()
	{
		int selected = sources.SelectedIndex;
		sources.Items.Clear();
		foreach (Source s in lib.View.Sources.Values)
		{
			sources.Items.Add(((s.Mounted == null) ? "  离线    " : "  在线    ") + s.Label + "      " + (s.Mounted ?? s.Folder));
		}
		if (selected >= 0 && selected < sources.Items.Count)
		{
			sources.SelectedIndex = selected;
		}
	}

	private async void Toggle(object? sender, EventArgs args)
	{
		power.Enabled = false; password.Enabled=false; startup.Enabled=false; retry.Stop();
		try
		{
			if (server == null)
			{
				if (!(network.SelectedItem is Endpoint ep))
				{
					throw new IOException("请连接家庭网络后重新打开拾景。");
				}
				if(options.Password!=null){
                    options=options with {Address=ep.Ip.ToString(), Adapter=ep.Name};
                    Storage.Save(settings,options);
                }
                GalleryServer fresh = new GalleryServer(lib, ep,options.Password);
				try
				{
					await fresh.Start();
				}
				catch
				{
					await fresh.Stop();
					throw;
				}
				server = fresh;
				network.Enabled = false;
				power.Text = "停止共享";
				addr.Text = server.Url;
				pin.Text = options.Password==null?"配对码   " + server.Code:"固定密码已启用";
                tray.Text="拾景 · "+server.Url;
			}
			else
			{
				await server.Stop();
				server = null;
				network.Enabled = true;
				power.Text = "开启局域网";
				addr.Text = "已停止共享";
				pin.Text = "未开启";tray.Text="拾景 · 未共享";
			}
		}
		catch (Exception ex)
		{
			RestoreWindow(); MessageBox.Show(ex.GetBaseException().Message, "连接失败");
		}
		finally
		{
			power.Enabled = true; password.Enabled=true; startup.Enabled=true;
		}
	}

	private async void PickFolder(object? sender, EventArgs args)
	{
		FolderBrowserDialog d = new FolderBrowserDialog
		{
			Description = "选一个长期在线的本地磁盘目录，程序会在里面创建 .HomeLens-v1",
			UseDescriptionForTitle = true
		};
		try
		{
			if (d.ShowDialog() != DialogResult.OK)
			{
				return;
			}
			try
			{
				if (!Source.Safe(d.SelectedPath) || Path.GetPathRoot(d.SelectedPath).Length != 3)
				{
					throw new IOException("请选择本机磁盘目录，请避开链接或缓存子目录。");
				}
				Directory.CreateDirectory(Path.GetDirectoryName(pref));
				if (lib != null)
				{
					if (MessageBox.Show("重启后使用新位置。各位置的图库和预览独立保存，原缓存不会被迁移或清除。", "切换图库位置", MessageBoxButtons.OKCancel) == DialogResult.OK)
					{
						Storage.Save(pref, d.SelectedPath);
						Quit();
					}
				}
				else
				{
					await LoadLibrary(d.SelectedPath);
					Storage.Save(pref, d.SelectedPath);
				}
			}
			catch (Exception ex)
			{
				MessageBox.Show(ex.Message, "未能选择位置");
			}
		}
		finally
		{
			((IDisposable)(object)d)?.Dispose();
		}
	}

	private async Task LoadLibrary(string dir)
	{
		choose.Enabled = false;
		status.Text = "正在读取硬盘目录与已有缓存，请稍候…";
		try
		{
			Library loaded = await Task.Run(delegate
			{
				Cache cache = new Cache(dir);
				try
				{
					return new Library(cache, dir, cancel.Token);
				}
				catch
				{
					cache.Dispose();
					throw;
				}
			});
			if (cancel.IsCancellationRequested)
			{
				loaded.CacheStore.Dispose();
				return;
			}
			lib = loaded;
			cache = lib.CacheStore;
		}
		catch
		{
			status.Text = "缓存位置无法打开，请重新选择。";
			throw;
		}
		finally
		{
			choose.Enabled = true;
		}
		location.Text = dir;
		choose.Text = "切换图库位置";
		Button button = add;
		Button button2 = remove;
		Button button3 = sync;
		bool flag = (power.Enabled = true);
		bool flag3 = (button3.Enabled = flag);
		bool enabled = (button2.Enabled = flag3);
		button.Enabled = enabled;
		RefreshList();
		pulse.Start();
		lib.Observe();
	}

	private void AddFolder(object? sender, EventArgs args)
	{
		FolderBrowserDialog d = new FolderBrowserDialog
		{
			Description = "只选择要在手机上浏览的媒体文件夹",
			UseDescriptionForTitle = true,
			ShowNewFolderButton = false
		};
		try
		{
			if (d.ShowDialog() != DialogResult.OK)
			{
				return;
			}
			string label = Interaction.InputBox("给这块硬盘或文件夹起个容易辨认的名字", "添加媒体文件夹", new DirectoryInfo(d.SelectedPath).Name);
			if (string.IsNullOrWhiteSpace(label))
			{
				return;
			}
			try
			{
				lib.Add(Source.Create(d.SelectedPath, label));
				RefreshList();
				lib.UpdateWatches();
			}
			catch (Exception ex)
			{
				MessageBox.Show(ex.Message, "添加失败");
			}
		}
		finally
		{
			((IDisposable)(object)d)?.Dispose();
		}
	}

	private void RemoveFolder(object? sender, EventArgs args)
	{
		if (sources.SelectedIndex < 0)
		{
			return;
		}
		Source s = lib.View.Sources.Values.ElementAt(sources.SelectedIndex);
		if (MessageBox.Show("将“" + s.Label + "”移出手机图库？原文件保留，旧预览会按缓存顺序清理。", "移出列表", MessageBoxButtons.OKCancel) != DialogResult.OK)
		{
			return;
		}
		try
		{
			lib.Remove(s.Id);
			RefreshList();
			lib.UpdateWatches();
		}
		catch (Exception ex)
		{
			MessageBox.Show(ex.Message);
		}
	}
}
