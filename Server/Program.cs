using System;
using System.Threading;
using System.Windows.Forms;

namespace HomeLens;

internal static class Program
{
	[STAThread]
	private static int Main(string[] args)
	{
		Application.EnableVisualStyles();
		Application.SetCompatibleTextRenderingDefault(false);
		Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
		if (args != null && args.Length == 1 && args[0] == "--verify")
		{
			return Diagnostics.Run();
		}
		bool created;
		using (new Mutex(initiallyOwned: true, "Local\\HomeLens.Win.2026", out created))
		{
			if (!created)
			{
				MessageBox.Show("拾景已在运行。请双击系统托盘里的拾景图标。", "拾景 · 共享文件夹");
				return 0;
			}
			Application.Run(new Dashboard(hidden: Array.IndexOf(args,"--tray")>=0));
			return 0;
		}
	}
}
