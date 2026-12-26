using System.IO;

namespace HomeLens;

public sealed class InsufficientSpaceException : IOException
{
	public InsufficientSpaceException(string message)
		: base(message)
	{
	}
}
