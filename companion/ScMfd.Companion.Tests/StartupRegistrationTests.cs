using System.Text.RegularExpressions;
using Xunit;

namespace ScMfd.Companion.Tests;

public class StartupRegistrationTests
{
    [Fact]
    public void WindowsAutostartUsesCurrentUserRunKeyAndQuotedExecutable()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        const string relative = "ScMfd.Companion/MainForm.Startup.cs";
        while (dir != null && !File.Exists(Path.Combine(dir.FullName, relative)))
            dir = dir.Parent;
        Assert.NotNull(dir);
        var source = File.ReadAllText(Path.Combine(dir!.FullName, relative));
        var key = Regex.Match(source, "private const string RunKey = @\"([^\"]*)\";");
        Assert.True(key.Success);
        Assert.Equal(@"Software\Microsoft\Windows\CurrentVersion\Run", key.Groups[1].Value);
        Assert.Contains("Registry.CurrentUser.CreateSubKey(RunKey", source);
        Assert.Contains(@"return $""\""{exe}\"" --autostart"";", source);
    }
}
