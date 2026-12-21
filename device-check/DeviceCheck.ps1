param([switch]$Check, [string]$AdbPath)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms,System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()
$probe = Join-Path $PSScriptRoot 'probe.sh'
function Find-Adb {
    if ($AdbPath) { return $AdbPath }
    foreach ($candidate in @(
        (Join-Path $PSScriptRoot 'platform-tools/adb.exe'),
        (Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe')
    )) { if (Test-Path -LiteralPath $candidate) { return $candidate } }
    $command = Get-Command adb.exe -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    return ''
}
function Start-Adb([string]$Exe, [string]$Arguments, [string]$InputText) {
    $info = New-Object Diagnostics.ProcessStartInfo
    $info.FileName = $Exe
    $info.Arguments = $Arguments
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.StandardOutputEncoding = [Text.Encoding]::UTF8
    $info.StandardErrorEncoding = [Text.Encoding]::UTF8
    $process = [Diagnostics.Process]::Start($info)
    $stdout = $process.StandardOutput.ReadToEndAsync()
    $stderr = $process.StandardError.ReadToEndAsync()
    if ($InputText) {
        $bytes = [Text.Encoding]::UTF8.GetBytes($InputText)
        $process.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length)
    }
    $process.StandardInput.Close()
    [pscustomobject]@{ Process=$process; Output=$stdout; Error=$stderr; Deadline=[DateTime]::UtcNow.AddSeconds(20) }
}
function Get-Report($Run) {
    if ($Run.Process.ExitCode -ne 0) {
        $detail = $Run.Error.GetAwaiter().GetResult()
        if ($detail -match 'unauthorized') { throw '请在平板屏幕上允许 USB 调试，然后重试。' }
        if ($detail -match 'more than one') { throw '检测到多台设备，请只保留要体检的一台。' }
        if ($detail -match 'no devices|offline|not found') { throw '未连接到平板，请检查 USB 线和 USB 调试。' }
        throw "ADB 体检失败。$detail"
    }
    $report = $Run.Output.GetAwaiter().GetResult()
    if ($report -notmatch '^format=milinos-device-probe-v1\r?\n') { throw '平板没有返回可识别的体检报告。' }
    return $report
}
$adb = Find-Adb
$source = [IO.File]::ReadAllText($probe).Replace("`r`n","`n")
if ($Check) {
    $run = Start-Adb $adb 'shell -T sh -s' $source
    try {
        if (!$run.Process.WaitForExit(20000)) { $run.Process.Kill(); throw '体检超时' }
        Get-Report $run
    } finally { $run.Process.Dispose() }
    exit
}
$form = New-Object System.Windows.Forms.Form
$form.Text = 'MilinOS 设备体检'
$form.StartPosition = 'CenterScreen'
$form.ClientSize = [Drawing.Size]::new(710,560)
$form.MinimumSize = [Drawing.Size]::new(640,440)
$form.Font = [Drawing.Font]::new('Microsoft YaHei UI',10)
$form.BackColor = [Drawing.Color]::FromArgb(243,247,253)
$layout = New-Object System.Windows.Forms.TableLayoutPanel
$layout.Dock = 'Fill'
$layout.Padding = [Windows.Forms.Padding]::new(22)
$layout.ColumnCount = 1
$layout.RowCount = 7
foreach ($height in @(45,44,38,44,100,34,44)) {
    $mode = if ($height -eq 100) {'Percent'} else {'Absolute'}
    [void]$layout.RowStyles.Add([Windows.Forms.RowStyle]::new($mode,$height))
}
$form.Controls.Add($layout)
function New-Label([string]$Text) {
    $label = New-Object System.Windows.Forms.Label
    $label.Text = $Text
    $label.Dock = 'Fill'
    return $label
}
$title = New-Label 'MilinOS 设备体检'
$title.Font = [Drawing.Font]::new('Microsoft YaHei UI',20,[Drawing.FontStyle]::Bold)
$layout.Controls.Add($title,0,0)
$layout.Controls.Add((New-Label '用 USB 连接平板，在平板上允许 USB 调试，然后点击开始体检。体检无需 Root。'),0,1)
$pathRow = New-Object Windows.Forms.TableLayoutPanel
$pathRow.Dock = 'Fill'
$pathRow.ColumnCount = 2
[void]$pathRow.ColumnStyles.Add([Windows.Forms.ColumnStyle]::new('Percent',100))
[void]$pathRow.ColumnStyles.Add([Windows.Forms.ColumnStyle]::new('Absolute',140))
$path = New-Object Windows.Forms.TextBox
$path.Dock = 'Fill'
$path.ReadOnly = $true
$path.Text = $adb
$pathRow.Controls.Add($path,0,0)
function New-Button([string]$Text) {
    $button = New-Object Windows.Forms.Button
    $button.Text = $Text
    $button.AutoSize = $true
    return $button
}
$browse = New-Button '选择 adb.exe'
$browse.Dock = 'Fill'
$pathRow.Controls.Add($browse,1,0)
$layout.Controls.Add($pathRow,0,2)
$start = New-Button '开始体检'
$start.BackColor = [Drawing.Color]::FromArgb(42,92,182)
$start.ForeColor = [Drawing.Color]::White
$start.FlatStyle = 'Flat'
$layout.Controls.Add($start,0,3)
$form.AcceptButton = $start
$reportBox = New-Object Windows.Forms.TextBox
$reportBox.Dock = 'Fill'
$reportBox.Multiline = $true
$reportBox.ReadOnly = $true
$reportBox.ScrollBars = 'Vertical'
$reportBox.BackColor = [Drawing.Color]::White
$layout.Controls.Add($reportBox,0,4)
$status = New-Label $(if ($adb) {'等待体检'} else {'请选择 Android Platform-Tools 中的 adb.exe。'})
$layout.Controls.Add($status,0,5)
$copy = New-Button '复制报告'
$copy.Enabled = $false
$layout.Controls.Add($copy,0,6)
$state = @{ Run = $null }
$timer = New-Object Windows.Forms.Timer
$timer.Interval = 150
$browse.Add_Click({
    $dialog = New-Object Windows.Forms.OpenFileDialog
    try {
        $dialog.Filter = 'Android ADB (adb.exe)|adb.exe'
        if ($dialog.ShowDialog($form) -eq 'OK') { $path.Text = $dialog.FileName; $status.Text = '等待体检' }
    } finally { $dialog.Dispose() }
})
$copy.Add_Click({
    try { [Windows.Forms.Clipboard]::SetText($reportBox.Text); $status.Text = '已复制。可以把报告发给适配者。' }
    catch { $status.Text = '剪贴板忙，请重试或在报告框里手动复制。' }
})
$start.Add_Click({
    if (!$path.Text -or !(Test-Path -LiteralPath $path.Text)) { $status.Text = '请先选择 adb.exe。'; return }
    $reportBox.Clear()
    $copy.Enabled = $false
    try {
        $state.Run = Start-Adb $path.Text 'shell -T sh -s' $source
        $start.Enabled = $false
        $browse.Enabled = $false
        $status.Text = '正在读取设备信息…'
        $timer.Start()
    } catch { $status.Text = $_.Exception.Message }
})
$timer.Add_Tick({
    $run = $state.Run
    if (!$run.Process.HasExited -and [DateTime]::UtcNow -lt $run.Deadline) { return }
    $timer.Stop()
    try {
        if (!$run.Process.HasExited) { $run.Process.Kill(); throw '体检超时，请检查平板的 USB 调试授权。' }
        $reportBox.Text = (Get-Report $run) -replace '\r?\n',"`r`n"
        $copy.Enabled = $true
        $status.Text = '体检完成。请复制报告，并单独说明平板是否已有可用 Root。'
    } catch { $status.Text = $_.Exception.Message }
    finally {
        $run.Process.Dispose()
        $state.Run = $null
        $start.Enabled = $true
        $browse.Enabled = $true
    }
})
$form.Add_FormClosed({
    $timer.Dispose()
    if ($state.Run) {
        if (!$state.Run.Process.HasExited) { $state.Run.Process.Kill() }
        $state.Run.Process.Dispose()
    }
})
[void]$form.ShowDialog()
$form.Dispose()

