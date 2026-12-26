using System;
using System.IO;
using System.Linq;
using System.Collections.Generic;
using System.Collections.Concurrent;
using System.Threading;
using System.Threading.Tasks;

namespace HomeLens;

public sealed partial class Library
{
    readonly Dictionary<string,FileSystemWatcher> watches=new();
    readonly ConcurrentDictionary<string,ConcurrentDictionary<string,byte>> dirty=new();

    bool full;
    long lastChange;
    public void Observe()
    {
        stop.Register(()=>{ lock(watches){foreach(var w in watches.Values)w.Dispose();watches.Clear();} });
        UpdateWatches();
        // Reconcile once for changes made while this application was closed.
        _=Scan();
    }
    public void UpdateWatches()
    {
        lock(watches){
            if(stop.IsCancellationRequested)return;
            var sources=View.Sources;
            foreach(var id in watches.Keys.ToArray()){
                if(sources.TryGetValue(id,out var src)&&src.Mounted==watches[id].Path&&watches[id].EnableRaisingEvents)continue;
                watches[id].Dispose();watches.Remove(id);
            }
            foreach(var src in sources.Values){
                if(src.Mounted is not string path||watches.ContainsKey(src.Id))continue;
                Mark(src.Id,"");
                try{
                    var w=new FileSystemWatcher(path){IncludeSubdirectories=true,InternalBufferSize=32768,
                        NotifyFilter=NotifyFilters.LastWrite|NotifyFilters.Size|NotifyFilters.DirectoryName|NotifyFilters.FileName};
                    w.Changed+=(_,e)=>Mark(src.Id,e.FullPath);
                    w.Created+=(_,e)=>Mark(src.Id,e.FullPath);
                    w.Deleted+=(_,e)=>Mark(src.Id,e.FullPath);
                    w.Renamed+=(_,e)=>{Mark(src.Id,e.OldFullPath);Mark(src.Id,e.FullPath);};
                    w.Error+=(_,_)=>Mark(src.Id,"");
                    watches[src.Id]=w;w.EnableRaisingEvents=true;
                }catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or ArgumentException){
                    Status="目录监听不可用，请手动刷新";
                }
            }
        }
    }
    void Mark(string id,string path)
    {
        if(stop.IsCancellationRequested||path.Contains(@"\.HomeLens-v1\",StringComparison.OrdinalIgnoreCase))return;
        lock(dirty){
            var changes=dirty.GetOrAdd(id,_=>new(StringComparer.OrdinalIgnoreCase));
            if(changes.Count>=2048){changes.Clear();path="";}
            if(!changes.ContainsKey(""))changes[path]=0;
            lastChange=Environment.TickCount64;
        }
    }
    public void FlushChanges()
    {
        if(!dirty.IsEmpty&&!Busy&&Environment.TickCount64-Interlocked.Read(ref lastChange)>900)_=Scan(false);
    }

    bool ApplyFiles(Source src,string path,IEnumerable<string> paths)
    {
        var entries=View.Items.Where(x=>x.Root==src.Id).ToDictionary(x=>x.Relative,StringComparer.OrdinalIgnoreCase);
        bool changed=false;
        foreach(var name in paths){
            stop.ThrowIfCancellationRequested();
            if(name==""||Directory.Exists(name))return false;
            string rel=Path.GetRelativePath(path,name);
            if(Path.IsPathRooted(rel)||rel.StartsWith("..\\")||rel=="..")return false;
            var file=new FileInfo(name);
            if(!file.Exists&&!entries.ContainsKey(rel)){
                if(entries.Keys.Any(k=>k.StartsWith(rel+"\\",StringComparison.OrdinalIgnoreCase)))return false;
                continue;
            }
            if(!Media.Photos.Contains(file.Extension)&&!Media.Videos.Contains(file.Extension))continue;
            if(!file.Exists||!Source.Safe(name)||(file.Attributes&(FileAttributes.Hidden|FileAttributes.System))!=0){
                changed|=entries.Remove(rel);continue;
            }
            for(var dir=file.Directory;dir!=null&&!dir.FullName.Equals(path,StringComparison.OrdinalIgnoreCase);dir=dir.Parent)
                if((dir.Attributes&(FileAttributes.Hidden|FileAttributes.System))!=0)return false;
            var item=Item.From(src,path,file);
            if(!entries.TryGetValue(rel,out var old)||old.Id!=item.Id){entries[rel]=item;changed=true;}
        }
        if(changed&&src.Mounted==path&&Source.VolumeId(Path.GetPathRoot(path))==src.Volume)
            Commit(src,entries.Values.ToList());
        return true;
    }
    void Commit(Source src,List<Item> list)
    {
        lock(gate){
            if(!roots.Contains(src))return;
            if(File.Exists(FileFor(src.Id))&&View.Items.Count(x=>x.Root==src.Id)==list.Count&&list.All(x=>View.Lookup.ContainsKey(x.Id)))return;
            Storage.Save(FileFor(src.Id),list);
            Publish(View.Items.Where(x=>x.Root!=src.Id).Concat(list));
        }
    }
}
