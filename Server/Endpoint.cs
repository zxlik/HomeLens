using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;

namespace HomeLens;

public record Endpoint(IPAddress Ip, IPAddress Mask, string Name)
{
	public override string ToString()
	{
		return Name + "  ·  " + Ip;
	}

	public static bool Private(IPAddress a)
	{
		return a.GetAddressBytes() is [10, _, _, _]
			or [172, >= 16 and <= 31, _, _]
			or [192, 168, _, _];
	}

	public bool Accept(IPAddress address)
	{
		if (IPAddress.IsLoopback(Ip))
		{
			return IPAddress.IsLoopback(address);
		}
		if (!Private(address))
		{
			return false;
		}
		byte[] a = Ip.GetAddressBytes();
		byte[] b = address.GetAddressBytes();
		byte[] m = Mask.GetAddressBytes();
		return Enumerable.Range(0, 4).All((int i) => (a[i] & m[i]) == (b[i] & m[i]));
	}

	public static IEnumerable<Endpoint> Networks()
	{
		foreach (NetworkInterface n in NetworkInterface.GetAllNetworkInterfaces().Where(delegate(NetworkInterface networkInterface)
		{
			bool flag = networkInterface.OperationalStatus == OperationalStatus.Up;
			if (flag)
			{
				NetworkInterfaceType networkInterfaceType = networkInterface.NetworkInterfaceType;
				bool flag2 = ((networkInterfaceType == NetworkInterfaceType.Ethernet || networkInterfaceType == NetworkInterfaceType.Wireless80211) ? true : false);
				flag = flag2;
			}
			return flag;
		}))
		{
			foreach (UnicastIPAddressInformation a in n.GetIPProperties().UnicastAddresses)
			{
				if (a.Address.AddressFamily == AddressFamily.InterNetwork && Private(a.Address))
				{
					yield return new Endpoint(a.Address, a.IPv4Mask, n.Name);
				}
			}
		}
	}
}
