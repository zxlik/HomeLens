using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;

namespace HomeLens;

// Built once per immutable scan snapshot. Only indexed media contribute entries.
// A request can select a node in this tree; it never supplies an OS directory.
internal sealed class FolderIndex
{
    private static readonly StringComparer Names = StringComparer.Create(
        CultureInfo.GetCultureInfo("zh-CN"), CompareOptions.IgnoreCase | CompareOptions.NumericOrdering);
    private readonly Dictionary<string, Node> roots = new(StringComparer.Ordinal);

    internal sealed class Node(string name)
    {
        internal string Name { get; } = name;
        internal long LastAdded { get; private set; }
        internal int Count { get; private set; }
        internal string? Cover {get;private set;}
        internal int NestedVideos {get;private set;}
        internal long LatestPhoto {get;private set;}
        internal long LatestVideo {get;private set;}
        internal int Matching(string kind)=>kind=="video"?NestedVideos:kind=="photo"?Count-NestedVideos:Count;
        internal long Latest(string kind)=>kind=="video"?LatestVideo:kind=="photo"?LatestPhoto:Math.Max(LatestVideo,LatestPhoto);
        void Include(Item item){
            Count++;
            LastAdded=System.Math.Max(LastAdded,item.Added);
            if(item.Video){NestedVideos++; LatestVideo=Math.Max(LatestVideo,item.Ticks);}
            else {if(item.Ticks>LatestPhoto||Cover==null)Cover=item.Id; LatestPhoto=Math.Max(LatestPhoto,item.Ticks);}
        }
        internal int VideoCount { get; private set; }
        internal Dictionary<string, Node> Children { get; } = new(StringComparer.OrdinalIgnoreCase);
        internal List<Item> Files { get; } = new();
        internal Node[] Subfolders { get; private set; } = [];
        internal Item[] ByName { get; private set; } = [];

        internal void Add(Item item)
        {
            Node node = this;
            node.Include(item);
            int start = 0, end;
            while ((end = item.Relative.IndexOf('\\', start)) >= 0)
            {
                string part = item.Relative[start..end];
                if (!node.Children.TryGetValue(part, out Node child))
                    node.Children[part] = child = new Node(part);
                node = child;
                node.Include(item);
                start = end + 1;
            }
            node.Files.Add(item);
            if (item.Video) node.VideoCount++;
        }

        internal void Complete()
        {
            Subfolders = Children.Values.OrderBy(x => x.Name, Names).ThenBy(x => x.Name, StringComparer.Ordinal).ToArray();
            // Items arrive in descending modification time, retained in Files.
            ByName = Files.OrderBy(x => x.Relative, Names).ThenBy(x => x.Relative, StringComparer.Ordinal).ToArray();
        }
    }

    internal FolderIndex(Item[] items)
    {
        foreach (Item item in items)
        {
            if (!roots.TryGetValue(item.Root, out Node root))
                roots[item.Root] = root = new Node("");
            root.Add(item);
        }
        var pending = new Stack<Node>(roots.Values);
        while (pending.TryPop(out Node node))
        {
            node.Complete();
            foreach (Node child in node.Subfolders) pending.Push(child);
        }
    }

    internal Node Find(string source, string folder)
    {
        if (!roots.TryGetValue(source, out Node node)) return new Node("");
        foreach (var part in folder.Split('\\', StringSplitOptions.RemoveEmptyEntries))
            if (!node.Children.TryGetValue(part, out node)) return new Node("");
        return node;
    }
}
