# Opens a small window that creates the release signing key and copies the values GitHub needs.
# Run: powershell -STA -ExecutionPolicy Bypass -File scripts\signing-key.ps1
# The key is saved outside the repository. Passwords are never written to disk by this script.
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()

function Find-Keytool {
    $c = @()
    if ($env:JAVA_HOME) { $c += Join-Path $env:JAVA_HOME 'bin\keytool.exe' }
    $c += 'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe'
    $c += Get-ChildItem 'C:\Program Files\Microsoft\jdk-*\bin\keytool.exe' -ErrorAction SilentlyContinue | ForEach-Object FullName
    $cmd = Get-Command keytool -ErrorAction SilentlyContinue
    if ($cmd) { $c += $cmd.Source }
    $c | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
}

$form = New-Object Windows.Forms.Form -Property @{
    Text = 'DroidLux signing key'; Width = 560; Height = 680; StartPosition = 'CenterScreen'
    FormBorderStyle = 'FixedDialog'; MaximizeBox = $false; Font = New-Object Drawing.Font('Segoe UI', 10)
}
$y = 16
function Add-Label($text, $h = 24, $bold = $false) {
    $l = New-Object Windows.Forms.Label -Property @{ Text = $text; Left = 20; Top = $script:y; Width = 500; Height = $h }
    if ($bold) { $l.Font = New-Object Drawing.Font('Segoe UI', 12, [Drawing.FontStyle]::Bold) }
    $form.Controls.Add($l); $script:y += $h; $l
}
function Add-Field($label, $value = '', $secret = $false) {
    Add-Label $label 22 | Out-Null
    $t = New-Object Windows.Forms.TextBox -Property @{ Left = 20; Top = $script:y; Width = 500; Text = $value }
    if ($secret) { $t.UseSystemPasswordChar = $true }
    $form.Controls.Add($t); $script:y += 36; $t
}

Add-Label 'Create your release signing key' 30 $true | Out-Null
Add-Label "Every DroidLux release must be signed with the same key, or phones refuse the update. Keep a backup of the key file and the password somewhere safe." 60 | Out-Null
$name  = Add-Field 'Name on the certificate' 'Thorrden'
$alias = Add-Field 'Key alias' 'droidlux'
$pw1   = Add-Field 'Password (at least 6 characters)' '' $true
$pw2   = Add-Field 'Repeat password' '' $true
$dir   = Add-Field 'Save key in folder (outside the repository)' (Join-Path $env:USERPROFILE 'DroidLux-signing')
$repo  = Add-Field 'GitHub repository (owner/name)' 'Thorrden/DroidLux'
$envBox = New-Object Windows.Forms.CheckBox -Property @{
    Left = 20; Top = $y; Width = 500; Height = 24; Text = 'Also set it up for signed release builds on this PC'
}
$form.Controls.Add($envBox); $y += 36

$create = New-Object Windows.Forms.Button -Property @{ Left = 20; Top = $y; Width = 160; Height = 34; Text = 'Create or open key' }
$form.Controls.Add($create)
$status = New-Object Windows.Forms.Label -Property @{ Left = 190; Top = ($y + 6); Width = 330; Height = 40 }
$form.Controls.Add($status); $y += 48

# Shown after the key exists: one button per GitHub secret.
$copyRow = New-Object Windows.Forms.FlowLayoutPanel -Property @{ Left = 20; Top = $y; Width = 510; Height = 80; Visible = $false }
$form.Controls.Add($copyRow)
$state = @{ b64 = '' }
function Add-Copy($text, [scriptblock]$value) {
    $b = New-Object Windows.Forms.Button -Property @{ Text = $text; AutoSize = $true; Height = 32 }
    $b.Add_Click({ Set-Clipboard -Value (& $value); $status.Text = "Copied. Paste it into the matching GitHub secret." }.GetNewClosure())
    $copyRow.Controls.Add($b)
}
Add-Copy 'Copy KEYSTORE_BASE64' { $state.b64 }
Add-Copy 'Copy password' { $pw1.Text }
Add-Copy 'Copy alias' { $alias.Text }
$open = New-Object Windows.Forms.Button -Property @{ Text = 'Open GitHub secrets page'; AutoSize = $true; Height = 32 }
$open.Add_Click({ Start-Process "https://github.com/$($repo.Text.Trim())/settings/secrets/actions" })
$copyRow.Controls.Add($open)

$create.Add_Click({
    $status.ForeColor = [Drawing.Color]::DarkRed
    if ($pw1.Text.Length -lt 6) { $status.Text = 'The password needs at least 6 characters.'; return }
    if ($pw1.Text -ne $pw2.Text) { $status.Text = 'The passwords do not match.'; return }
    if (-not $alias.Text.Trim()) { $status.Text = 'Enter a key alias.'; return }
    $keytool = Find-Keytool
    if (-not $keytool) { $status.Text = 'keytool was not found. Install a JDK or Android Studio.'; return }
    New-Item -ItemType Directory -Force -Path $dir.Text | Out-Null
    $file = Join-Path $dir.Text 'droidlux-release.jks'
    # The password goes through an environment variable so it never shows in the process list.
    $env:DL_SIGN_PW = $pw1.Text
    if (Test-Path $file) {
        # Existing key: never replace it, only check the password and alias so its values can be copied.
        $out = & $keytool -list -keystore $file -alias $alias.Text.Trim() -storepass:env DL_SIGN_PW 2>&1
        $ok = $LASTEXITCODE -eq 0
        Remove-Item Env:DL_SIGN_PW
        if (-not $ok) { $status.Text = 'A key exists here, but the password or alias does not match it.'; return }
    } else {
        $dname = 'CN=' + ($name.Text -replace '[,=+<>#;"\\]', ' ')
        $out = & $keytool -genkeypair -keystore $file -storetype PKCS12 -keyalg RSA -keysize 4096 -validity 10000 `
            -alias $alias.Text.Trim() -dname $dname -storepass:env DL_SIGN_PW -keypass:env DL_SIGN_PW 2>&1
        Remove-Item Env:DL_SIGN_PW
        if (-not (Test-Path $file)) { $status.Text = "keytool failed: $out"; return }
    }

    $state.b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($file))
    if ($envBox.Checked) {
        [Environment]::SetEnvironmentVariable('DROIDLUX_KEYSTORE', $file, 'User')
        [Environment]::SetEnvironmentVariable('DROIDLUX_KEY_ALIAS', $alias.Text.Trim(), 'User')
        [Environment]::SetEnvironmentVariable('DROIDLUX_KEYSTORE_PASSWORD', $pw1.Text, 'User')
        [Environment]::SetEnvironmentVariable('DROIDLUX_KEY_PASSWORD', $pw1.Text, 'User')
    }
    $status.ForeColor = [Drawing.Color]::DarkGreen
    $status.Text = "Key saved to $file"
    $create.Enabled = $false
    $copyRow.Visible = $true
    [Windows.Forms.MessageBox]::Show(
        "Key ready at:`n$file`n`nBack up this file and the password now. If either is lost, you cannot publish updates under the same signature.`n`nOn GitHub, add these repository secrets (the password is used for both):`nDROIDLUX_KEYSTORE_BASE64, DROIDLUX_KEYSTORE_PASSWORD, DROIDLUX_KEY_ALIAS, DROIDLUX_KEY_PASSWORD",
        'Key created') | Out-Null
})

[void]$form.ShowDialog()
