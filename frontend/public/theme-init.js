// Apply a stored light/dark choice before first paint (see ThemeService). A file, not an inline script, so the
// Content-Security-Policy can allow scripts from this origin only (see SecurityConfig).
try {
  var t = localStorage.getItem('theme');
  if (t === 'light' || t === 'dark') document.documentElement.dataset.theme = t;
} catch (e) {}
