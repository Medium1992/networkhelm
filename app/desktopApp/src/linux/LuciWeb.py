import os
import sys
from urllib.parse import urlsplit

os.environ["GDK_BACKEND"] = "x11"
try:
    import gi
    gi.require_version("Gtk", "3.0")
    gi.require_version("GdkX11", "3.0")
    gi.require_version("WebKit2", "4.1")
    from gi.repository import Gdk, GdkX11, GLib, Gtk, WebKit2
except (ImportError, ValueError):
    sys.exit(2)

url = sys.stdin.readline().strip()
site = urlsplit(url)
allow_untrusted = site.scheme == "https" and sys.stdin.readline().strip() == "true"
if site.scheme not in ("https", "http") or site.username is not None or not (site.path.startswith("/cgi-bin/luci/") or site.path in ("/", "/ui/")):
    sys.exit(1)
display = Gdk.Display.get_default()
if not display:
    sys.exit(2)
parent = GdkX11.X11Window.foreign_new_for_display(display, int(sys.argv[1]))
if not parent:
    sys.exit(2)
pid = int(sys.argv[2])
window = Gtk.Window(type=Gtk.WindowType.POPUP)
browser = WebKit2.WebView.new_with_context(WebKit2.WebContext.new_ephemeral())


def navigation(view, decision, kind):
    if kind == WebKit2.PolicyDecisionType.NEW_WINDOW_ACTION:
        decision.ignore()
        return True
    if kind == WebKit2.PolicyDecisionType.NAVIGATION_ACTION:
        target = urlsplit(decision.get_navigation_action().get_request().get_uri())
        if target.scheme != site.scheme or target.netloc != site.netloc:
            decision.ignore()
            return True
    return False


def tls_failed(view, uri, certificate, errors):
    target = urlsplit(uri)
    if not allow_untrusted or target.scheme != site.scheme or target.netloc != site.netloc:
        return False
    view.get_context().allow_tls_certificate_for_host(certificate, site.hostname)
    view.load_uri(uri)
    return True


def fit():
    if os.getppid() != pid or parent.is_destroyed():
        Gtk.main_quit()
        return False
    window.resize(max(1, parent.get_width()), max(1, parent.get_height()))
    return True


def failed(view, event, uri, error):
    if not error.matches(WebKit2.network_error_quark(), WebKit2.NetworkError.CANCELLED):
        Gtk.main_quit()
    return False


browser.connect("decide-policy", navigation)
browser.connect("load-failed-with-tls-errors", tls_failed)
browser.connect("load-failed", failed)
browser.connect("web-process-terminated", lambda *_: Gtk.main_quit())
window.connect("destroy", lambda *_: Gtk.main_quit())
window.add(browser)
window.realize()
window.get_window().reparent(parent, 0, 0)
fit()
window.show_all()
GLib.timeout_add(180, fit)
browser.load_uri(url)
Gtk.main()
