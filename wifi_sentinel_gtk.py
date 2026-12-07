#!/usr/bin/env python3
"""
=============================================================================
 GLOBAL OPIFEX HUB-SIEM • WIFI SENTINEL NATIVE GTK 3 LINUX DESKTOP DEFENDER
 Global Opifex Innovative Solutions (GOIS)
 Lead Architect: Liberty Tendai Kondo <libertykondo9836@gmail.com>
 Host Node: Pergamus / Beitbridge Core Autonomous Node
 Desktop Environment: Linux Mint Cinnamon (GTK 3.0 Native)
 Governance: POTRAZ CDPA [Chapter 12:07] • ISC2 SSCP D1/D4 • CISSP D5/D8
 System Posture: BENEDICTUS & VIRIDITAS
 Capabilities Adopted: WiFi Sentinel Android Apex Core (ZeroToleranceDuplicationGuard,
                      RogueApSentryEngine, IotChipsetSecurityEngine,
                      GatewayDiagnosticsManager, BluetoothSentryScanner)
=============================================================================
"""

import os
import sys
import time
import socket
import threading
import subprocess
from datetime import datetime

import gi
gi.require_version('Gtk', '3.0')
gi.require_version('Gdk', '3.0')
from gi.repository import Gtk, Gdk, GLib, Pango

# Import data acquisition primitives from existing desktop defender module
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
try:
    from wifi_sentinel_desktop import (
        collect_full_report,
        mask_mac,
        LinuxFirewallEnforcer,
        LinuxAirspaceScanner,
        LinuxMintProtectionEngine,
        GatewayDiagnosticsManager,
        connect_to_network,
        VERSION as DESKTOP_VERSION
    )
except ImportError:
    print("[!] Error importing wifi_sentinel_desktop.py primitives", file=sys.stderr)
    sys.exit(1)

CSS_DARK_THEME = b"""
window {
    background-color: #0b0f19;
    color: #e2e8f0;
}
headerbar {
    background: #111827;
    border-bottom: 2px solid #00e5ff;
}
.title {
    color: #00e5ff;
    font-weight: bold;
    font-size: 13pt;
}
.subtitle {
    color: #10b981;
    font-size: 9.5pt;
}
frame {
    border: 1px solid #1e293b;
    border-radius: 6px;
    background-color: #0f172a;
    padding: 8px;
}
treeview {
    background-color: #0f172a;
    color: #e2e8f0;
    font-family: monospace;
    font-size: 9.5pt;
}
treeview:selected {
    background-color: #0284c7;
    color: #ffffff;
}
treeview header button {
    background-color: #1e293b;
    color: #00e5ff;
    font-weight: bold;
    border: none;
    padding: 6px;
}
button {
    background: #1e293b;
    color: #00e5ff;
    border: 1px solid #334155;
    border-radius: 4px;
    padding: 5px 12px;
    font-weight: bold;
    font-size: 9pt;
}
button:hover {
    background: #334155;
    color: #38bdf8;
}
button.danger {
    background: #7f1d1d;
    color: #fecaca;
    border-color: #991b1b;
}
button.danger:hover {
    background: #991b1b;
}
button.success {
    background: #065f46;
    color: #a7f3d0;
    border-color: #047857;
}
button.success:hover {
    background: #047857;
}
button.accent {
    background: #1e1b4b;
    color: #a5b4fc;
    border-color: #4338ca;
}
button.accent:hover {
    background: #312e81;
}
checkbutton {
    color: #e2e8f0;
    font-weight: bold;
}
statusbar {
    background-color: #111827;
    color: #94a3b8;
    font-size: 9pt;
}
.diag-card {
    background-color: #111827;
    border: 1px solid #1e293b;
    border-radius: 8px;
    padding: 12px;
}
"""

class WifiSentinelGtkApp(Gtk.Window):
    def __init__(self):
        super().__init__(title="Global Opifex • WiFi Sentinel Desktop Defender")
        self.set_default_size(1140, 760)
        self.set_position(Gtk.WindowPosition.CENTER)
        self.connect("destroy", Gtk.main_quit)

        self.apply_styling()

        # Airspace state
        self.dedupe_enabled = True
        self.last_report = None

        # Main Layout Box
        main_vbox = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        self.add(main_vbox)

        # 1. Custom Header Banner with Tactical Risk Score Badge
        header_hbox = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
        header_hbox.set_property("margin-top", 8)
        header_hbox.set_property("margin-bottom", 4)
        header_hbox.set_property("margin-left", 12)
        header_hbox.set_property("margin-right", 12)

        header_vbox = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=3)

        lbl_title = Gtk.Label()
        lbl_title.set_markup("<span font='13' weight='bold' foreground='#00e5ff'>🛡️ GLOBAL OPIFEX • WIFI SENTINEL DESKTOP DEFENDER (G4035 / PERGAMUS)</span>")
        lbl_title.set_xalign(0.0)
        header_vbox.pack_start(lbl_title, False, False, 0)

        self.lbl_subtitle = Gtk.Label()
        self.lbl_subtitle.set_markup("<span font='9.5' foreground='#10b981'>Host: Pergamus | Posture: BENEDICTUS &amp; VIRIDITAS | Telemetry Initializing...</span>")
        self.lbl_subtitle.set_xalign(0.0)
        header_vbox.pack_start(self.lbl_subtitle, False, False, 0)

        header_hbox.pack_start(header_vbox, True, True, 0)

        # Risk Score Badge
        self.lbl_risk_badge = Gtk.Label()
        self.lbl_risk_badge.set_markup("<span font='11' weight='bold' background='#065f46' foreground='#a7f3d0'> RISK: 15/100 • SECURE </span>")
        header_hbox.pack_end(self.lbl_risk_badge, False, False, 0)

        main_vbox.pack_start(header_hbox, False, False, 0)

        # 2. Notebook with 5 Tabs (Adopted from Android WiFi Sentinel Suite)
        self.notebook = Gtk.Notebook()
        self.notebook.set_property("margin-left", 10)
        self.notebook.set_property("margin-right", 10)
        main_vbox.pack_start(self.notebook, True, True, 0)

        # Tab 1: Wi-Fi Airspace Radar & Rogue AP Sentry
        tab_airspace = self.build_airspace_tab()
        self.notebook.append_page(tab_airspace, Gtk.Label(label="🛰️ Airspace & Rogue AP Sentry"))

        # Tab 2: Subnet Inventory & Zero-Tolerance Duplication Guard
        tab_subnet = self.build_subnet_tab()
        self.notebook.append_page(tab_subnet, Gtk.Label(label="📡 Subnet & Duplication Guard"))

        # Tab 3: Gateway Diagnostics & RF Health
        tab_gateway = self.build_gateway_tab()
        self.notebook.append_page(tab_gateway, Gtk.Label(label="🌐 Gateway Diagnostics & RF Health"))

        # Tab 4: Host Hardening, Rogue Sockets & BLE Sentry
        tab_hardening = self.build_hardening_tab()
        self.notebook.append_page(tab_hardening, Gtk.Label(label="🛡️ Host Sockets & BLE Sentry"))

        # Tab 5: Linux Mint 22.3 (Zena) PC & Kernel Protection
        tab_mint = self.build_mint_protection_tab()
        self.notebook.append_page(tab_mint, Gtk.Label(label="🐧 Linux Mint Protection"))

        # Tab 6: Zero-Trust Mandate & POTRAZ Compliance
        tab_policy = self.build_policy_tab()
        self.notebook.append_page(tab_policy, Gtk.Label(label="⚙️ Zero-Trust Mandate & POTRAZ"))

        # 3. Main Action Toolbar (Bottom)
        toolbar = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        toolbar.set_property("margin-left", 10)
        toolbar.set_property("margin-right", 10)
        toolbar.set_property("margin-bottom", 6)

        btn_refresh = Gtk.Button(label="🔄 Full Sweep")
        btn_refresh.connect("clicked", lambda b: self.trigger_async_refresh())
        toolbar.pack_start(btn_refresh, False, False, 0)

        btn_roam_g4035 = Gtk.Button(label="⚡ Roam to G4035 (5 GHz Alpha)")
        btn_roam_g4035.get_style_context().add_class("success")
        btn_roam_g4035.connect("clicked", self.on_roam_g4035_clicked)
        toolbar.pack_start(btn_roam_g4035, False, False, 0)

        btn_signin = Gtk.Button(label="🔑 2nd Sign-In Portal")
        btn_signin.get_style_context().add_class("accent")
        btn_signin.connect("clicked", self.on_open_portal_clicked)
        toolbar.pack_start(btn_signin, False, False, 0)

        btn_test_gw = Gtk.Button(label="🧪 Test Gateway")
        btn_test_gw.connect("clicked", self.on_test_gateway_clicked)
        toolbar.pack_start(btn_test_gw, False, False, 0)

        btn_block = Gtk.Button(label="⛔ Quarantine Selected MAC")
        btn_block.get_style_context().add_class("danger")
        btn_block.connect("clicked", self.on_block_clicked)
        toolbar.pack_start(btn_block, False, False, 0)

        btn_flush = Gtk.Button(label="🧹 Flush Drop Rules")
        btn_flush.connect("clicked", self.on_flush_clicked)
        toolbar.pack_start(btn_flush, False, False, 0)

        main_vbox.pack_start(toolbar, False, False, 0)

        # 4. Status Bar
        self.statusbar = Gtk.Statusbar()
        self.status_ctx = self.statusbar.get_context_id("wifi_sentinel")
        self.statusbar.push(self.status_ctx, "WiFi Sentinel Ready. Automated telemetry polling armed.")
        main_vbox.pack_start(self.statusbar, False, False, 0)

        # Initial Scan & Periodic Polling (every 10 seconds)
        self.trigger_async_refresh()
        GLib.timeout_add_seconds(10, self.on_timer_refresh)

    def apply_styling(self):
        style_provider = Gtk.CssProvider()
        style_provider.load_from_data(CSS_DARK_THEME)
        Gtk.StyleContext.add_provider_for_screen(
            Gdk.Screen.get_default(),
            style_provider,
            Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION
        )

    # -------------------------------------------------------------------------
    # TAB 1: WI-FI AIRSPACE & ROGUE AP SENTRY (Adopted from Android)
    # -------------------------------------------------------------------------
    def build_airspace_tab(self):
        vbox = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        vbox.set_property("margin", 6)

        subbar = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)

        self.chk_dedupe = Gtk.CheckButton(label="🔘 Zero-Tolerance Deduplication (Optimal Transceiver per Frequency Band)")
        self.chk_dedupe.set_active(True)
        self.chk_dedupe.connect("toggled", self.on_dedupe_toggled)
        subbar.pack_start(self.chk_dedupe, False, False, 0)

        btn_connect_ap = Gtk.Button(label="📶 Connect / Roam to Selected AP")
        btn_connect_ap.get_style_context().add_class("success")
        btn_connect_ap.connect("clicked", self.on_connect_selected_ap)
        subbar.pack_end(btn_connect_ap, False, False, 0)

        btn_rescan_airspace = Gtk.Button(label="🔍 Scan Airspace")
        btn_rescan_airspace.connect("clicked", lambda b: self.trigger_async_refresh())
        subbar.pack_end(btn_rescan_airspace, False, False, 0)

        vbox.pack_start(subbar, False, False, 0)

        # TreeView for Airspace APs
        scroller = Gtk.ScrolledWindow()
        scroller.set_policy(Gtk.PolicyType.AUTOMATIC, Gtk.PolicyType.AUTOMATIC)

        # Model: Link(*), SSID, BSSID, Band, Chan, Signal, Security, Sentry Assessment, Dedupe Status
        self.airspace_store = Gtk.ListStore(str, str, str, str, int, str, str, str, str)
        self.tree_airspace = Gtk.TreeView(model=self.airspace_store)

        cols = [
            ("Link", 50),
            ("SSID", 130),
            ("BSSID (Transceiver)", 160),
            ("Band", 80),
            ("Chan", 60),
            ("Signal", 110),
            ("Security", 120),
            ("Rogue AP Sentry Assessment", 290),
            ("Airspace Deduplication", 160)
        ]
        for i, (col_title, min_w) in enumerate(cols):
            renderer = Gtk.CellRendererText()
            column = Gtk.TreeViewColumn(col_title, renderer, text=i)
            column.set_resizable(True)
            column.set_min_width(min_w)
            self.tree_airspace.append_column(column)

        scroller.add(self.tree_airspace)
        vbox.pack_start(scroller, True, True, 0)
        return vbox

    # -------------------------------------------------------------------------
    # TAB 2: SUBNET INVENTORY & DUPLICATION GUARD (Adopted from Android)
    # -------------------------------------------------------------------------
    def build_subnet_tab(self):
        vbox = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        vbox.set_property("margin", 6)

        scroller = Gtk.ScrolledWindow()
        scroller.set_policy(Gtk.PolicyType.AUTOMATIC, Gtk.PolicyType.AUTOMATIC)

        # Model: IP, MAC, Asset Identity, Chipset Classification, Duplication Status, MAC Class, CDPA Hash
        self.subnet_store = Gtk.ListStore(str, str, str, str, str, str, str)
        self.tree_subnet = Gtk.TreeView(model=self.subnet_store)

        cols = [
            ("IP Address", 130),
            ("Hardware MAC", 160),
            ("Asset Identity", 180),
            ("IoT / Chipset Profile", 220),
            ("Duplication Guard Status", 180),
            ("MAC Class", 130),
            ("CDPA Pseudonym Hash", 160)
        ]
        for i, (col_title, min_w) in enumerate(cols):
            renderer = Gtk.CellRendererText()
            column = Gtk.TreeViewColumn(col_title, renderer, text=i)
            column.set_resizable(True)
            column.set_min_width(min_w)
            self.tree_subnet.append_column(column)

        scroller.add(self.tree_subnet)
        vbox.pack_start(scroller, True, True, 0)
        return vbox

    # -------------------------------------------------------------------------
    # TAB 3: GATEWAY DIAGNOSTICS & RF HEALTH (Adopted from Android)
    # -------------------------------------------------------------------------
    def build_gateway_tab(self):
        vbox = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        vbox.set_property("margin", 14)

        lbl_head = Gtk.Label()
        lbl_head.set_markup("<span font='11.5' weight='bold' foreground='#00e5ff'>DEFAULT GATEWAY REAL-TIME DIAGNOSTICS &amp; RF INTEGRITY</span>")
        lbl_head.set_xalign(0.0)
        vbox.pack_start(lbl_head, False, False, 0)

        # Metric Card Frame
        card_frame = Gtk.Frame()
        card_frame.get_style_context().add_class("diag-card")
        card_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        card_box.set_property("margin", 10)

        self.lbl_gw_grade = Gtk.Label()
        self.lbl_gw_grade.set_markup("<span font='16' weight='bold' foreground='#10b981'>HEALTH GRADE: A (NOMINAL &amp; REACHABLE)</span>")
        self.lbl_gw_grade.set_xalign(0.0)
        card_box.pack_start(self.lbl_gw_grade, False, False, 0)

        grid = Gtk.Grid()
        grid.set_column_spacing(28)
        grid.set_row_spacing(8)

        self.lbl_gw_ip = Gtk.Label(xalign=0)
        self.lbl_gw_latency = Gtk.Label(xalign=0)
        self.lbl_gw_jitter = Gtk.Label(xalign=0)
        self.lbl_gw_loss = Gtk.Label(xalign=0)
        self.lbl_gw_admin = Gtk.Label(xalign=0)
        self.lbl_gw_dns = Gtk.Label(xalign=0)

        labels = [
            ("Target Gateway", self.lbl_gw_ip),
            ("Average Latency", self.lbl_gw_latency),
            ("Jitter (Delta)", self.lbl_gw_jitter),
            ("Packet Loss", self.lbl_gw_loss),
            ("HTTPS Admin (443)", self.lbl_gw_admin),
            ("DNS Server & Integrity", self.lbl_gw_dns)
        ]

        for idx, (title, widget) in enumerate(labels):
            lbl_k = Gtk.Label()
            lbl_k.set_markup(f"<span weight='bold' foreground='#94a3b8'>• {title}:</span>")
            lbl_k.set_xalign(0.0)
            grid.attach(lbl_k, 0, idx, 1, 1)
            grid.attach(widget, 1, idx, 1, 1)

        card_box.pack_start(grid, False, False, 0)
        card_frame.add(card_box)
        vbox.pack_start(card_frame, False, False, 0)

        # Diagnostic Summary
        self.lbl_gw_summary = Gtk.Label()
        self.lbl_gw_summary.set_markup("<span font='9.5' family='monospace' foreground='#e2e8f0'>Probing gateway metrics...</span>")
        self.lbl_gw_summary.set_xalign(0.0)
        vbox.pack_start(self.lbl_gw_summary, False, False, 0)

        return vbox

    # -------------------------------------------------------------------------
    # TAB 4: HOST HARDENING & BLE SENTRY (Adopted from Android)
    # -------------------------------------------------------------------------
    def build_hardening_tab(self):
        vbox = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        vbox.set_property("margin", 6)

        # Top section: Rogue socket listeners
        lbl_sockets = Gtk.Label()
        lbl_sockets.set_markup("<span font='10.5' weight='bold' foreground='#00e5ff'>LOCAL SOCKET LISTENERS &amp; BACKDOOR RADAR</span>")
        lbl_sockets.set_xalign(0.0)
        vbox.pack_start(lbl_sockets, False, False, 0)

        scroller_sockets = Gtk.ScrolledWindow()
        scroller_sockets.set_min_content_height(160)
        scroller_sockets.set_policy(Gtk.PolicyType.AUTOMATIC, Gtk.PolicyType.AUTOMATIC)

        self.listeners_store = Gtk.ListStore(int, str, str, str)
        self.tree_listeners = Gtk.TreeView(model=self.listeners_store)

        cols_s = [("Port", 80), ("Protocol", 90), ("Assessment", 140), ("Security Description", 380)]
        for i, (col_title, min_w) in enumerate(cols_s):
            renderer = Gtk.CellRendererText()
            column = Gtk.TreeViewColumn(col_title, renderer, text=i)
            column.set_resizable(True)
            column.set_min_width(min_w)
            self.tree_listeners.append_column(column)

        scroller_sockets.add(self.tree_listeners)
        vbox.pack_start(scroller_sockets, True, True, 0)

        sep = Gtk.Separator(orientation=Gtk.Orientation.HORIZONTAL)
        vbox.pack_start(sep, False, False, 4)

        # Bottom section: Bluetooth RF Perimeter Sentry
        lbl_ble = Gtk.Label()
        lbl_ble.set_markup("<span font='10.5' weight='bold' foreground='#00e5ff'>BLUETOOTH RF PERIMETER SENTRY (BEACONS, TRACKERS &amp; PERIPHERALS)</span>")
        lbl_ble.set_xalign(0.0)
        vbox.pack_start(lbl_ble, False, False, 0)

        scroller_ble = Gtk.ScrolledWindow()
        scroller_ble.set_min_content_height(140)
        scroller_ble.set_policy(Gtk.PolicyType.AUTOMATIC, Gtk.PolicyType.AUTOMATIC)

        # Model: MAC, Name, Type, Threat Assessment, CDPA Hash
        self.ble_store = Gtk.ListStore(str, str, str, str, str)
        self.tree_ble = Gtk.TreeView(model=self.ble_store)

        cols_b = [("Bluetooth MAC", 160), ("Device / Beacon Name", 200), ("Type", 130), ("RF Threat Assessment", 260), ("CDPA Hash", 160)]
        for i, (col_title, min_w) in enumerate(cols_b):
            renderer = Gtk.CellRendererText()
            column = Gtk.TreeViewColumn(col_title, renderer, text=i)
            column.set_resizable(True)
            column.set_min_width(min_w)
            self.tree_ble.append_column(column)

        scroller_ble.add(self.tree_ble)
        vbox.pack_start(scroller_ble, True, True, 0)

        return vbox

    # -------------------------------------------------------------------------
    # TAB 5: LINUX MINT 22.3 (ZENA) PC & KERNEL PROTECTION
    # -------------------------------------------------------------------------
    def build_mint_protection_tab(self):
        vbox = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        vbox.set_property("margin", 8)

        # Top summary banner card
        card_frame = Gtk.Frame()
        card_frame.get_style_context().add_class("diag-card")
        card_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        card_box.set_property("margin", 8)

        self.lbl_mint_headline = Gtk.Label()
        self.lbl_mint_headline.set_markup(
            "<span font='12.5' weight='bold' foreground='#10b981'>"
            "🐧 LINUX MINT 22.3 (ZENA) • CINNAMON DESKTOP &amp; KERNEL SHIELD: 100% FORTIFIED</span>"
        )
        self.lbl_mint_headline.set_xalign(0.0)
        card_box.pack_start(self.lbl_mint_headline, False, False, 0)

        self.lbl_mint_sub = Gtk.Label()
        self.lbl_mint_sub.set_markup(
            "<span font='9.5' foreground='#94a3b8'>Auditing Salve NetFilter, AppArmor MAC, Sysctl Exploit Shield, "
            "Watchdog Canary, SHA-256 FIM &amp; Sentinel YARA Radar...</span>"
        )
        self.lbl_mint_sub.set_xalign(0.0)
        card_box.pack_start(self.lbl_mint_sub, False, False, 0)

        # Action bar inside the Linux Mint Protection card
        action_bar = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        action_bar.set_property("margin-top", 4)

        btn_fortify = Gtk.Button(label="🛡️ Fortify Linux Mint (Salve + Opifex Defend)")
        btn_fortify.get_style_context().add_class("success")
        btn_fortify.connect("clicked", self.on_fortify_mint_clicked)
        action_bar.pack_start(btn_fortify, False, False, 0)

        btn_fim = Gtk.Button(label="🔍 Verify SHA-256 File Integrity (FIM)")
        btn_fim.get_style_context().add_class("accent")
        btn_fim.connect("clicked", self.on_fim_verify_clicked)
        action_bar.pack_start(btn_fim, False, False, 0)

        btn_yara = Gtk.Button(label="🧬 Run Sentinel YARA Malware Radar")
        btn_yara.connect("clicked", self.on_yara_scan_clicked)
        action_bar.pack_start(btn_yara, False, False, 0)

        card_box.pack_start(action_bar, False, False, 0)
        card_frame.add(card_box)
        vbox.pack_start(card_frame, False, False, 0)

        # Controls Table
        scroller = Gtk.ScrolledWindow()
        scroller.set_policy(Gtk.PolicyType.AUTOMATIC, Gtk.PolicyType.AUTOMATIC)

        # Model: Domain, Security Control, Status, Technical Telemetry Detail
        self.mint_store = Gtk.ListStore(str, str, str, str)
        self.tree_mint = Gtk.TreeView(model=self.mint_store)

        cols_m = [
            ("Protection Domain", 180),
            ("Linux Mint Security Control", 270),
            ("Status", 150),
            ("Technical Telemetry & Hardening Detail", 440)
        ]
        for i, (col_title, min_w) in enumerate(cols_m):
            renderer = Gtk.CellRendererText()
            column = Gtk.TreeViewColumn(col_title, renderer, text=i)
            column.set_resizable(True)
            column.set_min_width(min_w)
            self.tree_mint.append_column(column)

        scroller.add(self.tree_mint)
        vbox.pack_start(scroller, True, True, 0)

        return vbox

    # -------------------------------------------------------------------------
    # TAB 6: ZERO-TRUST MANDATE & POTRAZ COMPLIANCE
    # -------------------------------------------------------------------------
    def build_policy_tab(self):
        vbox = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        vbox.set_property("margin", 14)

        lbl_head = Gtk.Label()
        lbl_head.set_markup("<span font='11.5' weight='bold' foreground='#00e5ff'>G4035 BASE STATION ZERO-TRUST &amp; IOT SECURITY MANDATE</span>")
        lbl_head.set_xalign(0.0)
        vbox.pack_start(lbl_head, False, False, 0)

        grid = Gtk.Grid()
        grid.set_column_spacing(24)
        grid.set_row_spacing(10)

        policies = [
            ("Zero-Trust Isolation", "ENFORCED (Session-Based Verification on G4035 / GL0Bal4035)", "#10b981"),
            ("Nhunzvatunzva Barrier", "ACTIVE (Randomized LAA MACs dropped at Linux netfilter)", "#10b981"),
            ("Second Sign-In Gatekeeper", "ACTIVE (Lease authentication required via :8000/signin)", "#38bdf8"),
            ("IoT Protocol Filters", "DROP: MQTT (1883), Modbus (502), SSDP (1900), mDNS (5353)", "#f59e0b"),
            ("IoT Cloud Sinkholes", "SINKHOLED: iot.tuya.com, mqtt.espressif.com, iot.tendacn.com", "#f59e0b"),
            ("Airspace Attestation", "STRICT: Starlink G4035 5GHz (Alpha) + GL0Bal4035 Mesh + Tenda Bridge", "#10b981"),
            ("POTRAZ CDPA [Cap 12:07]", "COMPLIANT: Deterministic SHA-256 MAC &amp; IP Anonymization", "#a855f7")
        ]

        for row, (p_title, p_desc, p_color) in enumerate(policies):
            lbl_t = Gtk.Label()
            lbl_t.set_markup(f"<span weight='bold' foreground='#e2e8f0'>• {p_title}:</span>")
            lbl_t.set_xalign(0.0)
            grid.attach(lbl_t, 0, row, 1, 1)

            lbl_d = Gtk.Label()
            lbl_d.set_markup(f"<span foreground='{p_color}'>{p_desc}</span>")
            lbl_d.set_xalign(0.0)
            grid.attach(lbl_d, 1, row, 1, 1)

        vbox.pack_start(grid, False, False, 0)

        sep = Gtk.Separator(orientation=Gtk.Orientation.HORIZONTAL)
        vbox.pack_start(sep, False, False, 6)

        lbl_whitelist_title = Gtk.Label()
        lbl_whitelist_title.set_markup("<span font='10.5' weight='bold' foreground='#00e5ff'>VERIFIED ASSETS WHITELIST (PERGAMUS SOVEREIGN MATRIX):</span>")
        lbl_whitelist_title.set_xalign(0.0)
        vbox.pack_start(lbl_whitelist_title, False, False, 0)

        txt_whitelist = Gtk.Label()
        whitelist_text = (
            "<span font='monospace 9' foreground='#94a3b8'>"
            "1. 74:24:9F:23:F5:66 — Starlink Base Gateway Router (192.168.1.1 / WAN)\n"
            "2. 2C:3B:70:C9:64:DF — Pergamus Workstation (Host Autonomous Core)\n"
            "3. B4:0F:3B:7F:A3:F0 — Tenda Range Extender Bridge (Secondary Link)\n"
            "4. 5C:7D:AE:AC:2C:B1 — Liberty ZTE Smartphone (Mobile Terminal)\n"
            "5. CC:73:14:17:EA:8F — Liberty CUBOT Field Node (Authorized Field Terminal)\n"
            "</span>"
        )
        txt_whitelist.set_markup(whitelist_text)
        txt_whitelist.set_xalign(0.0)
        vbox.pack_start(txt_whitelist, False, False, 0)

        return vbox

    # -------------------------------------------------------------------------
    # TELEMETRY REFRESH LOGIC
    # -------------------------------------------------------------------------
    def trigger_async_refresh(self):
        self.statusbar.push(self.status_ctx, "Running full network, airspace & gateway telemetry sweep...")
        threading.Thread(target=self._worker_refresh, daemon=True).start()

    def _worker_refresh(self):
        try:
            report = collect_full_report()
            GLib.idle_add(self._update_gui, report)
        except Exception as e:
            GLib.idle_add(self._report_error, str(e))

    def _update_gui(self, report):
        self.last_report = report
        wifi = report.get("wifi", {})
        ssid = wifi.get("ssid", "Ethernet/AdHoc")
        rssi = wifi.get("rssi_dbm", "--")
        freq = wifi.get("frequency_ghz", "--")
        bssid = wifi.get("bssid", "--")
        ip = report.get("ip", "127.0.0.1")
        iface = report.get("iface", "lo")
        posture = report.get("security_posture", "BENEDICTUS")
        active_threats = report.get("active_threats_count", 0)

        # Update Subtitle & Risk Badge
        sub_text = (
            f"<span font='9.5' foreground='#10b981'>"
            f"Node: Pergamus | IP: {ip} ({iface}) | Active Link: <b>{ssid}</b> ({bssid} • {rssi} dBm • {freq}GHz) | "
            f"Posture: <b>{posture}</b></span>"
        )
        self.lbl_subtitle.set_markup(sub_text)

        risk = report.get("risk_assessment", {})
        score = risk.get("score", 15)
        level = risk.get("level", "SECURE")
        bg_col = "#065f46" if score < 30 else ("#854d0e" if score < 60 else "#7f1d1d")
        fg_col = "#a7f3d0" if score < 30 else ("#fef08a" if score < 60 else "#fecaca")
        self.lbl_risk_badge.set_markup(
            f"<span font='11' weight='bold' background='{bg_col}' foreground='{fg_col}'> RISK: {score}/100 • {level} </span>"
        )

        # 1. Update Airspace Table
        self.update_airspace_view()

        # 2. Update Subnet Table (Duplication Guard & IoT Classifications)
        self.subnet_store.clear()
        blocked_macs = set(report.get("firewall_blocked_macs", []))

        for dev in report.get("subnet_devices", []):
            raw_mac = dev.get("mac", "")
            is_blocked = raw_mac.upper() in blocked_macs or raw_mac.lower() in blocked_macs or dev.get("is_blocked", False)
            dup_status = dev.get("duplication_status", "🟢 AUTHORIZED" if dev.get("is_authorized") else "UNVERIFIED")
            if is_blocked:
                dup_status = "⛔ QUARANTINED"

            self.subnet_store.append([
                dev.get("ip", "--"),
                dev.get("mac", "--"),
                dev.get("asset_name", "Unknown Host"),
                dev.get("role", "Generic Peer"),
                dup_status,
                "Randomized (LAA)" if dev.get("is_randomized_mac") else "Hardware (BIA)",
                dev.get("pseudonym_hash", "--")
            ])

        # 3. Update Gateway Diagnostics
        gw = report.get("gateway_diagnostics", {})
        self.lbl_gw_ip.set_markup(f"<span foreground='#e2e8f0'>{gw.get('gateway_ip', '--')}</span>")
        self.lbl_gw_latency.set_markup(f"<span foreground='#38bdf8'><b>{gw.get('avg_latency_ms', 0)} ms</b></span>")
        self.lbl_gw_jitter.set_markup(f"<span foreground='#a5b4fc'>{gw.get('jitter_ms', 0)} ms</span>")
        self.lbl_gw_loss.set_markup(f"<span foreground='{'#10b981' if gw.get('packet_loss_pct', 0) == 0 else '#f87171'}'>{gw.get('packet_loss_pct', 0)}%</span>")
        self.lbl_gw_admin.set_markup(f"<span foreground='{'#10b981' if gw.get('has_encrypted_admin') else '#94a3b8'}'>{'Active (Port 443)' if gw.get('has_encrypted_admin') else 'Inactive (HTTP Only)'}</span>")
        dns_status = "🟢 Nominal" if not gw.get("is_dns_tampered") else "🚨 Tampered / Non-Standard"
        self.lbl_gw_dns.set_markup(f"<span foreground='#e2e8f0'>{gw.get('dns_server', 'Auto')} ({dns_status})</span>")

        grade = gw.get("health_grade", "A")
        grade_col = "#10b981" if grade in ("A+", "A") else ("#f59e0b" if grade == "B" else "#ef4444")
        self.lbl_gw_grade.set_markup(f"<span font='16' weight='bold' foreground='{grade_col}'>HEALTH GRADE: {grade} ({'EXCELLENT' if grade in ('A+', 'A') else 'EVALUATED'})</span>")
        self.lbl_gw_summary.set_markup(f"<span font='9.5' family='monospace' foreground='#e2e8f0'>{gw.get('summary', '')}</span>")

        # 4. Update Listeners Table
        self.listeners_store.clear()
        for lis in report.get("listeners", []):
            is_rogue = lis.get("is_rogue", False)
            self.listeners_store.append([
                lis.get("port", 0),
                lis.get("protocol", "TCP"),
                "🚨 ROGUE THREAT" if is_rogue else "🟢 NOMINAL",
                lis.get("desc", "Standard Endpoint Listener")
            ])

        # 5. Update Bluetooth Perimeter Sentry Table
        self.ble_store.clear()
        for bdev in report.get("bluetooth_perimeter", []):
            self.ble_store.append([
                bdev.get("mac", "--"),
                bdev.get("name", "Unknown Peripheral"),
                bdev.get("type", "PERIPHERAL"),
                bdev.get("desc", "Nominal"),
                bdev.get("pseudonym_hash", "--")
            ])

        # 6. Update Linux Mint 22.3 (Zena) Protection Tab
        mint = report.get("mint_protection", {})
        if mint:
            distro_lbl = mint.get("distro", "Linux Mint 22.3")
            kern_lbl = mint.get("kernel", "")
            desk_lbl = mint.get("desktop", "Cinnamon")
            score_pct = mint.get("protection_score", 100)
            passed_c = mint.get("passed_controls", 8)
            total_c = mint.get("total_controls", 8)
            mint_col = "#10b981" if score_pct == 100 else "#f59e0b"
            self.lbl_mint_headline.set_markup(
                f"<span font='12.5' weight='bold' foreground='{mint_col}'>"
                f"🐧 {distro_lbl.upper()} • KERNEL {kern_lbl} ({desk_lbl}) • PROTECTION: {score_pct}% ({passed_c}/{total_c} VERIFIED)</span>"
            )
            self.lbl_mint_sub.set_markup(
                f"<span font='9.5' foreground='#94a3b8'>"
                f"UFW Deny Rules: <b>{mint.get('ufw_deny_rules', 0)}</b> | "
                f"Watchdog Canary: <b>{'ARMED' if mint.get('watchdog_active') else 'STANDBY'}</b> | "
                f"SHA-256 FIM: <b>{mint.get('fim_verified', 0)}/{mint.get('fim_total', 0)}</b> | "
                f"Sentinel YARA Threats: <b>{mint.get('yara_threats', 0)}</b></span>"
            )
            self.mint_store.clear()
            for ctrl in mint.get("controls", []):
                self.mint_store.append([
                    ctrl.get("domain", "--"),
                    ctrl.get("control", "--"),
                    ctrl.get("status", "--"),
                    ctrl.get("detail", "--")
                ])

        now_str = datetime.now().strftime("%H:%M:%S")
        airspace_count = len(report.get("airspace", []))
        dedupe_count = len(report.get("airspace_deduped", []))
        self.statusbar.push(
            self.status_ctx,
            f"Sweep Complete at {now_str}. Airspace: {airspace_count} APs ({dedupe_count} deduped) | "
            f"Subnet Hosts: {len(report.get('subnet_devices', []))} | BLE Peers: {len(report.get('bluetooth_perimeter', []))} | "
            f"Threats: {active_threats} | Posture: {posture}"
        )

    def update_airspace_view(self):
        if not self.last_report:
            return
        self.airspace_store.clear()
        source_aps = self.last_report.get("airspace_deduped", []) if self.dedupe_enabled else self.last_report.get("airspace", [])

        for ap in source_aps:
            ssid_val = ap.get("ssid", "").strip()
            if not ssid_val or ssid_val in ("--", "[Hidden SSID]", "<HIDDEN_MESH_SSID>"):
                continue
            in_use_tag = "★ ACTIVE" if ap.get("in_use") else ""
            signal_disp = f"{ap.get('bars', '')} {ap.get('signal', 0)}%"
            dedupe_tag = "Optimal AP" if not ap.get("is_duplicate") else "Duplicate (Clone)"
            if ap.get("is_duplicate"):
                dedupe_tag = f"Duplicate ({ap.get('duplicate_reason', '')[:25]}...)"

            sentry_assessment = ap.get("sentry_assessment", ap.get("attestation", "External AP"))

            self.airspace_store.append([
                in_use_tag,
                ssid_val,
                ap.get("bssid", "--"),
                ap.get("band", "2.4 GHz"),
                ap.get("channel", 0),
                signal_disp,
                ap.get("security", "--"),
                sentry_assessment,
                dedupe_tag
            ])

    def on_dedupe_toggled(self, button):
        self.dedupe_enabled = button.get_active()
        self.update_airspace_view()

    def _report_error(self, err_msg):
        self.statusbar.push(self.status_ctx, f"Telemetry sweep error: {err_msg}")

    def on_timer_refresh(self):
        self.trigger_async_refresh()
        return True

    # -------------------------------------------------------------------------
    # USER ACTIONS
    # -------------------------------------------------------------------------
    def on_roam_g4035_clicked(self, widget):
        self.statusbar.push(self.status_ctx, "Roam command issued: Switching to G4035 5GHz Alpha...")
        threading.Thread(target=self._worker_roam, args=("G4035",), daemon=True).start()

    def on_connect_selected_ap(self, widget):
        selection = self.tree_airspace.get_selection()
        model, treeiter = selection.get_selected()
        if not treeiter:
            self._show_dialog("Select AP", "Please select a Wi-Fi Access Point from the Airspace table.", Gtk.MessageType.INFO)
            return

        ssid = model[treeiter][1]
        bssid = model[treeiter][2]
        target = ssid if ssid and ssid != "[Hidden SSID]" else bssid

        self.statusbar.push(self.status_ctx, f"Initiating connection to {target} ({bssid})...")
        threading.Thread(target=self._worker_roam, args=(target,), daemon=True).start()

    def _worker_roam(self, target):
        ok, msg = connect_to_network(target)
        GLib.idle_add(self._on_roam_done, ok, msg)

    def _on_roam_done(self, ok, msg):
        dialog_type = Gtk.MessageType.INFO if ok else Gtk.MessageType.ERROR
        self._show_dialog("Wi-Fi Roaming Action", msg, dialog_type)
        self.trigger_async_refresh()

    def on_open_portal_clicked(self, widget):
        url = "http://127.0.0.1:8000/signin"
        try:
            subprocess.Popen(["xdg-open", url], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self.statusbar.push(self.status_ctx, f"Opened G4035 2nd Sign-In Portal at {url}")
        except Exception as e:
            self._show_dialog("Portal Error", f"Failed to open browser: {e}\nNavigate manually to: {url}", Gtk.MessageType.ERROR)

    def on_test_gateway_clicked(self, widget):
        self.statusbar.push(self.status_ctx, "Executing deep gateway diagnostics...")
        gw_ip = self.last_report.get("gateway_ip", "192.168.1.1") if self.last_report else "192.168.1.1"

        def _run():
            diag = GatewayDiagnosticsManager.run_diagnostics(gw_ip)
            GLib.idle_add(self._on_test_gw_done, diag)

        threading.Thread(target=_run, daemon=True).start()

    def _on_test_gw_done(self, diag):
        self._show_dialog("Gateway Diagnostic Results", diag.get("summary", "Diagnostics Complete"), Gtk.MessageType.INFO)
        self.trigger_async_refresh()

    def on_block_clicked(self, widget):
        selection = self.tree_subnet.get_selection()
        model, treeiter = selection.get_selected()
        if not treeiter:
            self._show_dialog("Select Subnet Host", "Please select a device from the Subnet table to quarantine.", Gtk.MessageType.INFO)
            return

        mac = model[treeiter][1]
        ok, msg = LinuxFirewallEnforcer.block_mac(mac)
        self._show_dialog("Quarantine Action", msg, Gtk.MessageType.INFO if ok else Gtk.MessageType.ERROR)
        self.trigger_async_refresh()

    def on_flush_clicked(self, widget):
        ok, msg = LinuxFirewallEnforcer.flush_sentinel_rules()
        self._show_dialog("Firewall Flush", msg, Gtk.MessageType.INFO)
        self.trigger_async_refresh()

    def on_fortify_mint_clicked(self, widget):
        self.statusbar.push(self.status_ctx, "Executing Linux Mint Fortification (Salve Firewall Sync + Opifex Defend)...")

        def _run():
            ok, msg = LinuxMintProtectionEngine.run_fortify_mint()
            GLib.idle_add(self._on_mint_action_done, "Linux Mint Fortification", ok, msg)

        threading.Thread(target=_run, daemon=True).start()

    def on_fim_verify_clicked(self, widget):
        self.statusbar.push(self.status_ctx, "Verifying SHA-256 Sovereign File Integrity Ledger...")

        def _run():
            ok, msg = LinuxMintProtectionEngine.run_fim_verify()
            GLib.idle_add(self._on_mint_action_done, "SHA-256 File Integrity Audit", ok, msg)

        threading.Thread(target=_run, daemon=True).start()

    def on_yara_scan_clicked(self, widget):
        self.statusbar.push(self.status_ctx, "Running Sentinel YARA Malware Radar scan across workspace...")

        def _run():
            ok, msg = LinuxMintProtectionEngine.run_yara_scan()
            GLib.idle_add(self._on_mint_action_done, "Sentinel YARA Malware Radar", ok, msg)

        threading.Thread(target=_run, daemon=True).start()

    def _on_mint_action_done(self, title, ok, msg):
        self._show_dialog(title, msg, Gtk.MessageType.INFO if ok else Gtk.MessageType.ERROR)
        self.trigger_async_refresh()

    def _show_dialog(self, title, message, msg_type):
        dialog = Gtk.MessageDialog(
            transient_for=self,
            flags=0,
            message_type=msg_type,
            buttons=Gtk.ButtonsType.OK,
            text=title
        )
        dialog.format_secondary_text(message)
        dialog.run()
        dialog.destroy()

def main():
    app = WifiSentinelGtkApp()
    app.show_all()
    Gtk.main()

if __name__ == "__main__":
    main()
