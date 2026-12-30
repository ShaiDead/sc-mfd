using System.Drawing;
using System.Text.Json;
using System.Windows.Forms;
using QRCoder;
using ScMfd.Companion.Core;

namespace ScMfd.Companion;

public sealed partial class MainForm : Form
{
    private static readonly Color Bg = Color.FromArgb(11, 17, 26);
    private static readonly Color PanelBg = Color.FromArgb(20, 30, 44);
    private static readonly Color Accent = Color.FromArgb(79, 209, 197);
    private static readonly Color TextFg = Color.FromArgb(232, 240, 248);
    private static readonly Color DimFg = Color.FromArgb(142, 160, 182);

    private readonly CompanionConfig _config;
    private readonly DeviceStore _devices;
    private readonly PairingManager _pairing = new();
    private readonly ActionRateLimiter _rateLimiter = new();
    private readonly string _certFingerprint;
    private readonly WssServer _wss;
    private readonly NotifyIcon _trayIcon;

    private CancellationTokenSource _appCts = new();
    private CancellationTokenSource? _sourceCts;
    private ITelemetrySource? _activeSource;
    private SimulatorTelemetrySource? _simSource;
    private CancellationTokenSource? _logCts;
    private bool _exiting;
    private Action? _showSoundSettings;

    private readonly Label _lblStatus = new();
    private readonly Label _lblServer = new();
    private readonly TextBox _txtPassphrase = new();
    private readonly CheckBox _chkSimMode = new();
    private readonly CheckBox _chkGameLog = new();
    private readonly TextBox _txtGameLog = new();
    private readonly PictureBox _qrBox = new();
    private readonly TextBox _txtManualQr = new();
    private readonly ListBox _lstDevices = new();
    private readonly TextBox _txtLog = new();
    private readonly Button _btnSimSeat = new();
    private readonly Button _btnSimHp40 = new();
    private readonly Button _btnSimHp18 = new();
    private readonly Button _btnSimHp95 = new();

    public MainForm()
    {
        _config = ConfigStore.Load();
        InitializeSoundAlerts();
        _devices = new DeviceStore(ConfigStore.DevicesPath);
        var (cert, fp) = CertificateManager.LoadOrCreate(ConfigStore.CertPath);
        _certFingerprint = fp;
        _pairing.RegenerateSecret();

        _wss = new WssServer(
            _config.Port,
            cert,
            _devices,
            _pairing,
            _rateLimiter,
            () => _activeSource?.CurrentActions ?? ActionCatalog.DefaultActions,
            (action, holdMs, ct) => _activeSource is not null
                ? _activeSource.TriggerActionAsync(action, holdMs, ct)
                : Task.FromResult(new ActionTriggerResult("UNAVAILABLE", "Telemetry source inactive.")));

        _wss.ClientCountChanged += count => UiInvoke(() => UpdateServerLabel(count));
        _wss.ServerLog += msg => AppendLog(msg);
        _devices.DevicesChanged += () => UiInvoke(() => { RefreshDevices(); RefreshQr(); });

        Text = "SC MFD Companion — Unofficial Star Citizen Telemetry Bridge";
        Size = new Size(920, 640);
        MinimumSize = new Size(860, 580);
        BackColor = Bg;
        ForeColor = TextFg;
        Font = new Font("Segoe UI", 9.5f);
        StartPosition = FormStartPosition.CenterScreen;

        _trayIcon = BuildTrayIcon();
        BuildUi();
        RefreshDevices();
        RefreshQr();

        Load += (_, _) =>
        {
            _ = Task.Run(() => _wss.RunAsync(_appCts.Token));
            RestartTelemetrySource();
            RestartGameLogTailer();
        };

        FormClosing += (_, e) =>
        {
            if (!_exiting)
            {
                e.Cancel = true;
                Hide();
                _trayIcon.ShowBalloonTip(2000, "SC MFD Companion", "Running in the system tray.", ToolTipIcon.Info);
            }
            else
            {
                DisposeSoundAlerts();
                _appCts.Cancel();
                _sourceCts?.Cancel();
                _logCts?.Cancel();
                _trayIcon.Visible = false;
                _trayIcon.Dispose();
            }
        };
    }

    private NotifyIcon BuildTrayIcon()
    {
        var menu = new ContextMenuStrip();
        menu.Items.Add("Open Control Panel", null, (_, _) => { Show(); WindowState = FormWindowState.Normal; Activate(); });
        menu.Items.Add("PC Sound Alerts", null, (_, _) => _showSoundSettings?.Invoke());
        menu.Items.Add("Toggle Simulator Mode", null, (_, _) => UiInvoke(() => _chkSimMode.Checked = !_chkSimMode.Checked));
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Exit SC MFD Companion", null, (_, _) => { _exiting = true; Close(); });

        var icon = new NotifyIcon
        {
            Text = "SC MFD Companion",
            Icon = SystemIcons.Application,
            ContextMenuStrip = menu,
            Visible = true
        };
        icon.DoubleClick += (_, _) => { Show(); WindowState = FormWindowState.Normal; Activate(); };
        return icon;
    }

    private void BuildUi()
    {
        var root = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 2,
            RowCount = 2,
            Padding = new Padding(14),
            BackColor = Bg
        };
        root.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 58));
        root.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 42));
        root.RowStyles.Add(new RowStyle(SizeType.Absolute, 68));
        root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        Controls.Add(root);

        // Header
        var header = new Panel { Dock = DockStyle.Fill, BackColor = PanelBg, Padding = new Padding(12, 8, 12, 8) };
        _lblStatus.Text = "Starting telemetry bridge...";
        _lblStatus.ForeColor = Accent;
        _lblStatus.Font = new Font("Segoe UI", 11f, FontStyle.Bold);
        _lblStatus.AutoSize = true;
        _lblStatus.Location = new Point(12, 8);

        _lblServer.ForeColor = DimFg;
        _lblServer.AutoSize = true;
        _lblServer.Location = new Point(12, 36);
        UpdateServerLabel(0);

        var btnSound = MakeButton("PC Sound Alerts", 130, 27);
        btnSound.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        header.Resize += (_, _) => btnSound.Location = new Point(header.ClientSize.Width - btnSound.Width - 10, 5);
        btnSound.Location = new Point(740, 5);
        header.Controls.Add(btnSound);
        header.Controls.Add(_lblStatus);
        header.Controls.Add(_lblServer);
        root.Controls.Add(header, 0, 0);
        root.SetColumnSpan(header, 2);

        // Left column: Settings + Devices + Log
        var left = new FlowLayoutPanel
        {
            Dock = DockStyle.Fill,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoScroll = true,
            Padding = new Padding(0, 10, 10, 0)
        };

        var grpGame = MakeGroup("Star Citizen 5.0 Telemetry API (127.0.0.1:2942)", 480, 185);
        var lblPass = new Label { Text = "Game Telemetry Passphrase (stored encrypted with Windows DPAPI):", AutoSize = true, ForeColor = DimFg, Location = new Point(12, 24) };
        _txtPassphrase.Location = new Point(12, 46);
        _txtPassphrase.Width = 340;
        _txtPassphrase.UseSystemPasswordChar = true;
        _txtPassphrase.Text = ConfigStore.UnprotectPassphrase(_config.EncryptedPassphraseBase64);
        _txtPassphrase.BackColor = Bg;
        _txtPassphrase.ForeColor = TextFg;

        var btnSavePass = MakeButton("Save & Connect", 104, 26);
        btnSavePass.Location = new Point(360, 45);
        btnSavePass.Click += (_, _) =>
        {
            _config.EncryptedPassphraseBase64 = ConfigStore.ProtectPassphrase(_txtPassphrase.Text);
            _config.GameLogPath = _txtGameLog.Text;
            ConfigStore.Save(_config);
            AppendLog("Settings saved securely (DPAPI). Reconnecting...");
            RestartTelemetrySource();
            RestartGameLogTailer();
        };

        _chkSimMode.Text = "Simulator Mode (synthetic telemetry — no game required)";
        _chkSimMode.Checked = _config.SimulatorMode;
        _chkSimMode.AutoSize = true;
        _chkSimMode.Location = new Point(12, 82);
        _chkSimMode.CheckedChanged += (_, _) =>
        {
            _config.SimulatorMode = _chkSimMode.Checked;
            ConfigStore.Save(_config);
            RestartTelemetrySource();
        };

        _btnSimSeat.Text = "Toggle Seat";
        StyleSmallBtn(_btnSimSeat, 12, 110, 96);
        _btnSimSeat.Click += (_, _) => _simSource?.ToggleSeat();

        _btnSimHp40.Text = "HP 42% (Warn)";
        StyleSmallBtn(_btnSimHp40, 114, 110, 108);
        _btnSimHp40.Click += (_, _) => _simSource?.SetSimulatedHealth(42f);

        _btnSimHp18.Text = "HP 18% (Crit)";
        StyleSmallBtn(_btnSimHp18, 228, 110, 106);
        _btnSimHp18.Click += (_, _) => _simSource?.SetSimulatedHealth(18f);

        _btnSimHp95.Text = "HP 95%";
        StyleSmallBtn(_btnSimHp95, 340, 110, 76);
        _btnSimHp95.Click += (_, _) => _simSource?.SetSimulatedHealth(95f);

        _chkGameLog.Text = "Optional Game.log feed:";
        _chkGameLog.Checked = _config.GameLogEnabled;
        _chkGameLog.AutoSize = true;
        _chkGameLog.Location = new Point(12, 148);
        _chkGameLog.CheckedChanged += (_, _) =>
        {
            _config.GameLogEnabled = _chkGameLog.Checked;
            _config.GameLogPath = _txtGameLog.Text;
            ConfigStore.Save(_config);
            RestartGameLogTailer();
        };

        _txtGameLog.Location = new Point(176, 146);
        _txtGameLog.Width = 288;
        _txtGameLog.Text = _config.GameLogPath;
        _txtGameLog.BackColor = Bg;
        _txtGameLog.ForeColor = TextFg;

        var soundGroup = BuildSoundSettings();
        grpGame.Controls.AddRange(new Control[] { lblPass, _txtPassphrase, btnSavePass, _chkSimMode, _btnSimSeat, _btnSimHp40, _btnSimHp18, _btnSimHp95, _chkGameLog, _txtGameLog });
        left.Controls.Add(grpGame);
        left.Controls.Add(soundGroup);
        _showSoundSettings = () =>
        {
            Show();
            WindowState = FormWindowState.Normal;
            Activate();
            left.ScrollControlIntoView(soundGroup);
        };
        btnSound.Click += (_, _) => left.ScrollControlIntoView(soundGroup);

        var grpDev = MakeGroup("Paired Android Devices", 480, 125);
        _lstDevices.Location = new Point(12, 24);
        _lstDevices.Size = new Size(348, 86);
        _lstDevices.BackColor = Bg;
        _lstDevices.ForeColor = TextFg;

        var btnRevoke = MakeButton("Revoke", 96, 30);
        btnRevoke.Location = new Point(368, 24);
        btnRevoke.Click += (_, _) =>
        {
            if (_lstDevices.SelectedItem is string s && s.Contains('['))
            {
                var id = s.Split('[')[1].TrimEnd(']');
                if (_devices.Revoke(id))
                {
                    _wss.DisconnectDevice(id);
                    AppendLog($"Revoked device {id}.");
                }
            }
        };
        grpDev.Controls.AddRange(new Control[] { _lstDevices, btnRevoke });
        left.Controls.Add(grpDev);
        left.Controls.Add(BuildStartupSettings());

        var grpLog = MakeGroup("Bridge Event Log", 480, 175);
        _txtLog.Location = new Point(12, 24);
        _txtLog.Size = new Size(454, 138);
        _txtLog.Multiline = true;
        _txtLog.ReadOnly = true;
        _txtLog.ScrollBars = ScrollBars.Vertical;
        _txtLog.BackColor = Bg;
        _txtLog.ForeColor = DimFg;
        _txtLog.Font = new Font("Consolas", 8.5f);
        grpLog.Controls.Add(_txtLog);
        left.Controls.Add(grpLog);

        root.Controls.Add(left, 0, 1);

        // Right column: Pairing QR
        var right = new Panel { Dock = DockStyle.Fill, BackColor = PanelBg, Padding = new Padding(14), Margin = new Padding(0, 10, 0, 0) };
        var lblQrTitle = new Label
        {
            Text = "SCAN QR CODE IN SC MFD ANDROID APP",
            ForeColor = Accent,
            Font = new Font("Segoe UI", 9.5f, FontStyle.Bold),
            AutoSize = true,
            Location = new Point(14, 14)
        };
        _qrBox.Location = new Point(44, 46);
        _qrBox.Size = new Size(260, 260);
        _qrBox.SizeMode = PictureBoxSizeMode.Zoom;
        _qrBox.BackColor = Color.White;

        var btnNewQr = MakeButton("Regenerate Pairing QR", 260, 32);
        btnNewQr.Location = new Point(44, 318);
        btnNewQr.Click += (_, _) => { _pairing.RegenerateSecret(); RefreshQr(); AppendLog("Pairing QR regenerated."); };

        var lblManual = new Label { Text = "Manual pairing payload (copy if no camera):", ForeColor = DimFg, AutoSize = true, Location = new Point(14, 362) };
        _txtManualQr.Location = new Point(14, 384);
        _txtManualQr.Size = new Size(320, 68);
        _txtManualQr.Multiline = true;
        _txtManualQr.ReadOnly = true;
        _txtManualQr.BackColor = Bg;
        _txtManualQr.ForeColor = DimFg;
        _txtManualQr.Font = new Font("Consolas", 8f);

        var lblNote = new Label
        {
            Text = "Unofficial community tool. TLS WebSocket with cert pinning." + Environment.NewLine + "Never triggers actions automatically (user taps only).",
            ForeColor = DimFg,
            Font = new Font("Segoe UI", 8f),
            AutoSize = true,
            Location = new Point(14, 462)
        };

        right.Controls.AddRange(new Control[] { lblQrTitle, _qrBox, btnNewQr, lblManual, _txtManualQr, lblNote });
        root.Controls.Add(right, 1, 1);
    }

    private GroupBox MakeGroup(string title, int w, int h) => new()
    {
        Text = title,
        Width = w,
        Height = h,
        ForeColor = Accent,
        BackColor = PanelBg,
        Margin = new Padding(0, 0, 0, 10)
    };

    private Button MakeButton(string text, int w, int h) => new()
    {
        Text = text,
        Width = w,
        Height = h,
        FlatStyle = FlatStyle.Flat,
        BackColor = Color.FromArgb(30, 48, 68),
        ForeColor = TextFg
    };

    private void StyleSmallBtn(Button b, int x, int y, int w)
    {
        b.Location = new Point(x, y);
        b.Size = new Size(w, 26);
        b.FlatStyle = FlatStyle.Flat;
        b.BackColor = Color.FromArgb(28, 42, 60);
        b.ForeColor = TextFg;
    }

    private void UpdateServerLabel(int clients)
    {
        var ip = CertificateManager.GetPrimaryLanIp();
        _lblServer.Text = $"LAN WSS: wss://{ip}:{_config.Port}/ws  |  Connected phones: {clients}  |  Cert SHA-256: {_certFingerprint[..16]}…";
    }

    private void RefreshQr()
    {
        var payload = new PairingQrPayload
        {
            Host = CertificateManager.GetPrimaryLanIp(),
            Port = _config.Port,
            Fingerprint = _certFingerprint,
            PairSecret = _pairing.CurrentSecret
        };
        var json = JsonSerializer.Serialize(payload);
        _txtManualQr.Text = json;

        using var gen = new QRCodeGenerator();
        using var data = gen.CreateQrCode(json, QRCodeGenerator.ECCLevel.M);
        using var qr = new QRCode(data);
        var old = _qrBox.Image;
        _qrBox.Image = qr.GetGraphic(8);
        old?.Dispose();
    }

    private void RefreshDevices()
    {
        _lstDevices.Items.Clear();
        foreach (var d in _devices.GetAll())
            _lstDevices.Items.Add($"{d.Name} — last seen {d.LastSeenUtc.ToLocalTime():HH:mm:ss} [{d.DeviceId}]");
    }

    private void RestartTelemetrySource()
    {
        _sourceCts?.Cancel();
        ResetSoundForSourceSwitch();
        _sourceCts = CancellationTokenSource.CreateLinkedTokenSource(_appCts.Token);

        if (_config.SimulatorMode)
        {
            _simSource = new SimulatorTelemetrySource();
            _activeSource = _simSource;
        }
        else
        {
            _simSource = null;
            _activeSource = new GameGrpcTelemetrySource(() => ConfigStore.UnprotectPassphrase(_config.EncryptedPassphraseBase64), isGameRunning: IsStarCitizenRunning);
        }

        _btnSimSeat.Enabled = _btnSimHp40.Enabled = _btnSimHp18.Enabled = _btnSimHp95.Enabled = _config.SimulatorMode;

        var soundToken = _sourceCts.Token;
        var soundSource = _activeSource;
        _activeSource.TelemetryReceived += t =>
        {
            OnSoundTelemetry(t, soundToken);
            _wss.BroadcastTelemetry(t);
        };
        _activeSource.StatusChanged += _ => OnSoundSourceStatus(soundSource, soundToken);
        _activeSource.ActionsUpdated += a => _wss.BroadcastActions(a);
        _activeSource.LogReceived += l => { _wss.BroadcastLog(l); AppendLog($"[{l.Source}] {l.Message}"); };
        _activeSource.StatusChanged += s => UiInvoke(() => _lblStatus.Text = s);

        var src = _activeSource;
        var tok = _sourceCts.Token;
        _ = Task.Run(() => src.RunAsync(tok), tok);
    }

    private void RestartGameLogTailer()
    {
        _logCts?.Cancel();
        if (!_config.GameLogEnabled || string.IsNullOrWhiteSpace(_config.GameLogPath)) return;
        _logCts = CancellationTokenSource.CreateLinkedTokenSource(_appCts.Token);
        var tailer = new GameLogTailer();
        tailer.EntryParsed += e => { _wss.BroadcastLog(e); AppendLog($"[gamelog] {e.Message}"); };
        var tok = _logCts.Token;
        _ = Task.Run(() => tailer.RunAsync(_config.GameLogPath, tok), tok);
    }

    private void AppendLog(string msg)
    {
        UiInvoke(() =>
        {
            _txtLog.AppendText($"[{DateTime.Now:HH:mm:ss}] {msg}{Environment.NewLine}");
            if (_txtLog.TextLength > 16000) _txtLog.Text = _txtLog.Text[^8000..];
        });
    }

    private void UiInvoke(Action action)
    {
        if (IsDisposed) return;
        if (InvokeRequired) BeginInvoke(action);
        else action();
    }
}
