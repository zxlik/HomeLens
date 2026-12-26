using System;
using System.IO;
using System.Text;
using System.Security.Cryptography;
using System.Windows.Forms;
using Microsoft.Win32;

namespace HomeLens;

public record PasswordHash(string Salt,string Digest)
{
    public static PasswordHash Make(string input)
    {
        byte[] salt=RandomNumberGenerator.GetBytes(16);
        return new(Convert.ToBase64String(salt),Convert.ToBase64String(Derive(input,salt)));
    }
    static byte[] Derive(string s,byte[] salt) =>
        Rfc2898DeriveBytes.Pbkdf2(s,salt,600000,HashAlgorithmName.SHA256,32);
    public bool Matches(string input) => input.Length is >= 8 and <= 64 &&
        CryptographicOperations.FixedTimeEquals(Convert.FromBase64String(Digest),Derive(input,Convert.FromBase64String(Salt)));
}

internal sealed partial class Dashboard
{
    const string RunKey=@"Software\Microsoft\Windows\CurrentVersion\Run";
    static string Command => "\""+Application.ExecutablePath+"\" --tray";
    readonly string settings=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"HomeLens","access.json");
    record Options(PasswordHash? Password=null,string Address="",string Adapter="");
    Options options=new();
    NotifyIcon? tray;
    bool exiting, background;
    readonly Button password=new();
    readonly CheckBox startup=new(){AutoSize=true};
    readonly System.Windows.Forms.Timer retry=new(){Interval=5000};
    int tries;

    void Setup(bool hidden)
    {
        try {
            options=Storage.Load(settings,new Options());
            using var k=Registry.CurrentUser.OpenSubKey(RunKey);
            startup.Checked=(k?.GetValue("HomeLens") as string)==Command;
        } catch(Exception e){MessageBox.Show(e.Message,"读取启动配置失败");}
        background=hidden && startup.Checked;
        password.Text=options.Password==null?"设置固定密码":"修改固定密码";
        startup.Click+=(_,_)=>{
            try {
                if(startup.Checked && (options.Password==null || server==null))
                    throw new IOException("请先设置固定密码并开启局域网共享，再勾选自启。");
                using var k=Registry.CurrentUser.CreateSubKey(RunKey);
                if(startup.Checked) k.SetValue("HomeLens",Command);
                else k.DeleteValue("HomeLens",false);
            } catch(Exception e){ startup.Checked=!startup.Checked; MessageBox.Show(e.Message,"启动设置"); }
        };
        var menu=new ContextMenuStrip();
        menu.Items.Add("打开拾景",null,(_,_)=>RestoreWindow());
        menu.Items.Add("退出并停止共享",null,(_,_)=>Quit());
        tray=new NotifyIcon{Icon=Icon??System.Drawing.SystemIcons.Application,Text="拾景 · 未共享",ContextMenuStrip=menu,Visible=true};
        tray.DoubleClick+=(_,_)=>RestoreWindow();
        FormClosed+=(_,_)=>{retry.Dispose(); tray.Visible=false; tray.Dispose();menu.Dispose();};
        retry.Tick+=(_,_)=>AutoShare();
        if(background){ShowInTaskbar=false; WindowState=FormWindowState.Minimized;}
    }
    void RestoreWindow(){
        ShowInTaskbar=true; Show(); WindowState=FormWindowState.Normal;Activate();
    }
    internal void CheckWindowBehavior(){
        Close(); Application.DoEvents();
        if(Visible||ShowInTaskbar||IsDisposed)throw new IOException("关闭未收至托盘");
        RestoreWindow(); Application.DoEvents();
        if(!Visible||!ShowInTaskbar||WindowState==FormWindowState.Minimized)throw new IOException("恢复窗口失败");
    }
    void Quit(){exiting=true;retry.Stop();Close();}
    void AutoShare(){
        retry.Stop();
        if(lib==null||options.Password==null||server!=null||exiting){RestoreWindow();return;}
        network.Items.Clear();
        foreach(var ep in Endpoint.Networks()){
            network.Items.Add(ep);
            if(ep.Ip.ToString()==options.Address && ep.Name==options.Adapter) network.SelectedItem=ep;
        }
        if(network.SelectedIndex>=0)Toggle(null,EventArgs.Empty);
        else if(++tries<24)retry.Start();
        else {addr.Text="原网络不可用，请重新选择";RestoreWindow();}
    }
    void ChangePassword(object? sender,EventArgs e){
        if(server!=null){MessageBox.Show("请先停止共享，修改后重新开启。原连接将失效。");return;}
        using var dialog=new Form{Text="固定访问密码",ClientSize=new(410,212),Font=Font,StartPosition=FormStartPosition.CenterParent,FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false};
        var first=new TextBox{UseSystemPasswordChar=true,MaxLength=64};
        var again=new TextBox{UseSystemPasswordChar=true,MaxLength=64};
        var save=new Button{Text="保存"};
        void Row(Control c,int x,int y,int w){c.SetBounds(x,y,w,34);dialog.Controls.Add(c);}
        Row(new Label{Text="8–64 个字符，请使用家庭共享专用密码。"},20,16,375);
        Row(new Label{Text="新密码"},20,58,90);Row(first,115,54,270);
        Row(new Label{Text="再次输入"},20,103,94);Row(again,115,99,270);
        Row(save,270,155,115);dialog.AcceptButton=save;
        save.Click+=(_,_)=>{
            if(first.Text.Trim().Length<8||first.Text!=again.Text){MessageBox.Show("至少 8 个字符，且两次输入需一致。");return;}
            try{
                var next=options with {Password=PasswordHash.Make(first.Text)};
                Directory.CreateDirectory(Path.GetDirectoryName(settings)!);
                Storage.Save(settings,next); options=next;password.Text="修改固定密码";dialog.Close();
            }catch(Exception ex){MessageBox.Show(ex.Message);}
        };
        dialog.ShowDialog(this);
    }
}
