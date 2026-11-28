// Apply a stored light/dark choice before first paint (see ThemeService). A file, not an inline script, so the
// Content-Security-Policy can limit scripts to this origin (see SecurityConfig).
try {
  var t = localStorage.getItem('theme');
  if (t === 'light' || t === 'dark') document.documentElement.dataset.theme = t;
} catch (e) {}
