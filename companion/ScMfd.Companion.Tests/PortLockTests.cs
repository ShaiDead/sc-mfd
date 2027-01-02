using ScMfd.Companion.Core;
using Xunit;

namespace ScMfd.Companion.Tests;

public class PortLockTests
{
    [Theory]
    [InlineData("v_toggle_all_portlocks", "LOCKED")]
    [InlineData("v_toggle_all_portlocks", "UNLOCKED")]
    [InlineData("v_toggle_all_portlocks", "UNSPECIFIED")]
    [InlineData("v_lock_all_ports", "LOCKED")]
    [InlineData("v_lock_all_ports", "UNLOCKED")]
    [InlineData("v_lock_all_ports", "UNSPECIFIED")]
    [InlineData("v_unlock_all_ports", "LOCKED")]
    [InlineData("v_unlock_all_ports", "UNLOCKED")]
    [InlineData("v_unlock_all_ports", "UNSPECIFIED")]
    public void DoorLockFallback_DoesNotInterfereWithPortActions(string action, string doorsLocked)
    {
        Assert.Null(DoorLockFallback.Resolve(action, doorsLocked));
        Assert.False(DoorLockFallback.ShouldTryFallback("MAP_INACTIVE"));
    }
}
