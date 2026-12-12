# Security

Please report vulnerabilities privately through GitHub's "Report a vulnerability" (Security tab) rather than a public issue.

Things DroidLux already guards against: archive entries escaping the install folder (path traversal and symlink tricks), corrupted or tampered downloads (SHA-256 against the catalog), other apps on the device reaching the desktop (random per-session VNC password, 127.0.0.1 only, cleartext limited to localhost).

Not in scope: Linux inside DroidLux runs with your app's permissions. Anything you run there can read DroidLux's files and, if you turned on Phone storage, your shared storage.
