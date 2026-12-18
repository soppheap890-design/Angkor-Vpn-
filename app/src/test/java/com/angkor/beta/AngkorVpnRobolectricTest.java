package com.angkor.beta;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowConnectivityManager;
import org.robolectric.shadows.ShadowNetwork;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.shadows.ShadowNetworkInfo;
import org.robolectric.shadows.ShadowVpnService;

import de.blinkt.openvpn.core.ConnectionStatus;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Robolectric stability tests covering network switching (Wi-Fi <-> Mobile Data),
 * offline transitions, invalid configs, VPN permission denial, repeated connect/disconnect, and long-session stats.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {36})
public class AngkorVpnRobolectricTest {

    private Context context;
    private ConnectivityManager connectivityManager;
    private ShadowConnectivityManager shadowCm;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        shadowCm = Shadows.shadowOf(connectivityManager);
        ShadowVpnService.setPrepareResult(null);
        setActiveTransport(ConnectivityManager.TYPE_WIFI, NetworkCapabilities.TRANSPORT_WIFI);
    }

    @After
    public void tearDown() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @SuppressWarnings("deprecation")
    private void setActiveTransport(int legacyType, int transportCapability) {
        shadowCm.clearAllNetworks();

        NetworkInfo networkInfo = ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED,
                legacyType,
                0,
                true,
                true
        );
        Network network = ShadowNetwork.newInstance(legacyType + 100);
        shadowCm.addNetwork(network, networkInfo);
        shadowCm.setActiveNetworkInfo(networkInfo);

        NetworkCapabilities caps = ShadowNetworkCapabilities.newInstance();
        ShadowNetworkCapabilities shadowCaps = Shadows.shadowOf(caps);
        shadowCaps.addTransportType(transportCapability);
        shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
        shadowCm.setNetworkCapabilities(network, caps);
        shadowCm.setDefaultNetworkActive(true);
    }

    @Test
    public void testNoInternetFailsCleanlyWithoutFakeConnection() {
        shadowCm.clearAllNetworks();
        ConnectionMonitor monitor = ConnectionMonitor.getInstance(context);
        assertFalse(monitor.refreshNetworkAvailability());

        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        vpnManager.disconnect(true);
        boolean started = vpnManager.startOneTapConnection(false, null);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertFalse(started);
        assertEquals(OpenVpnManager.VpnState.FAILED, vpnManager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.NO_INTERNET, vpnManager.getLastErrorCategory());
    }

    @Test
    public void testInvalidConfigAndDnsAreRejected() {
        ConnectionMonitor monitor = ConnectionMonitor.getInstance(context);
        assertTrue(monitor.refreshNetworkAvailability());

        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        vpnManager.disconnect(true);

        VpnServer invalid = new VpnServer("bad_1", "Broken Relay", "JP", "Japan");
        invalid.setOvpnConfig("client\ndev tun\nremote 203.0.113.5 1194\ndhcp-option DNS invalid_ip\n");

        boolean started = vpnManager.connect(invalid);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertFalse(started);
        assertEquals(OpenVpnManager.VpnState.FAILED, vpnManager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.INVALID_CONFIG, vpnManager.getLastErrorCategory());
    }

    @Test
    public void testRepeatedConnectDisconnectAndNetworkTransportSwitch() {
        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        AutoConnectManager autoConnect = AutoConnectManager.getInstance(context);
        autoConnect.resetManualStopForUserConnect();

        VpnServer sampleServer = new VpnServer("vg_sample", "Japan • relay-1", "JP", "Japan");
        sampleServer.setOvpnConfig(
                "client\ndev tun\nproto tcp\nremote 203.0.113.55 443\n"
                        + "resolv-retry infinite\nnobind\npersist-key\npersist-tun\n"
                        + "auth-user-pass\n"
                        + "<ca>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</ca>\n"
        );
        sampleServer.setUsername("vpn");
        sampleServer.setPassword("vpn");
        boolean started = vpnManager.connect(sampleServer);
        assertTrue("Expected connect() to start, category=" + vpnManager.getLastErrorCategory(), started);
        assertEquals(OpenVpnManager.VpnState.CONNECTING, vpnManager.getCurrentState());
        assertTrue(vpnManager.isConnectedOrConnecting());

        // Duplicate one-tap trigger while already connecting must be ignored
        assertFalse(vpnManager.startOneTapConnection(false, null));

        // Authenticate and reach CONNECTED only when LEVEL_CONNECTED fires
        vpnManager.updateState("AUTH", "Server replied", 0, ConnectionStatus.LEVEL_CONNECTING_SERVER_REPLIED, new Intent());
        assertEquals(OpenVpnManager.VpnState.AUTHENTICATING, vpnManager.getCurrentState());

        vpnManager.updateState("CONNECTED", "SUCCESS", 0, ConnectionStatus.LEVEL_CONNECTED, new Intent());
        assertEquals(OpenVpnManager.VpnState.CONNECTED, vpnManager.getCurrentState());

        // Simulate Wi-Fi -> Mobile Data transport switch while CONNECTED
        setActiveTransport(ConnectivityManager.TYPE_MOBILE, NetworkCapabilities.TRANSPORT_CELLULAR);
        vpnManager.onNetworkTransportChanged(
                ConnectionMonitor.NetworkTransport.WIFI,
                ConnectionMonitor.NetworkTransport.CELLULAR
        );
        assertEquals(OpenVpnManager.VpnState.RECONNECTING, vpnManager.getCurrentState());

        // Manual disconnect resets auto-reconnect and cancels tasks
        vpnManager.disconnect(true);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(OpenVpnManager.VpnState.DISCONNECTED, vpnManager.getCurrentState());
        assertTrue(vpnManager.isManualDisconnectRequested());
        assertFalse(autoConnect.isAutoReconnectPending());
    }

    @Test
    public void testLongRunningSessionTelemetryAndStatsPersistence() {
        PreferencesManager prefs = PreferencesManager.getInstance(context);
        int sessionsBefore = prefs.getTotalSessions();
        long rxBefore = prefs.getTotalDownloadBytes();
        long txBefore = prefs.getTotalUploadBytes();

        ConnectionMonitor monitor = ConnectionMonitor.getInstance(context);
        monitor.onSessionConnected();
        monitor.onByteCountUpdate(512_000L, 128_000L, 512_000L, 128_000L);
        monitor.onSessionEnded();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(sessionsBefore + 1, prefs.getTotalSessions());
        assertEquals(rxBefore + 512_000L, prefs.getTotalDownloadBytes());
        assertEquals(txBefore + 128_000L, prefs.getTotalUploadBytes());
    }

    @Test
    public void testServerCooldownAvoidsFailedRelayAndRemembersLastSuccess() {
        FreeServerManager serverManager = FreeServerManager.getInstance(context);
        String id = "vg_test_relay_jp";
        serverManager.recordServerFailure(id);
        assertTrue(serverManager.isInCooldown(id));

        serverManager.recordServerSuccess(id);
        assertFalse(serverManager.isInCooldown(id));
        assertEquals(id, PreferencesManager.getInstance(context).getLastSuccessfulServerId(60_000L));
    }

    @Test
    public void testVpnPermissionDeniedFailsCleanly() {
        ShadowVpnService.setPrepareResult(new Intent("android.net.VpnService.CONFIRM"));
        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        vpnManager.disconnect(true);

        boolean started = vpnManager.startOneTapConnection(false, null);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertFalse(started);
        assertEquals(OpenVpnManager.VpnState.FAILED, vpnManager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.VPN_PERMISSION_DENIED, vpnManager.getLastErrorCategory());
    }

    @Test
    public void testImportFolderInitValidationRenameDeleteAndTempCleanup() throws Exception {
        FileManager fm = FileManager.getInstance(context);
        String folderDisplay = fm.initializeImportFolder();
        assertEquals(FileManager.IMPORT_FOLDER_DISPLAY_PATH, folderDisplay);
        assertTrue(fm.getInternalImportDir().exists());
        assertTrue(PreferencesManager.getInstance(context).isImportFolderInitialized());

        // Write valid .ovpn into internal import folder and verify scanning + validation
        java.io.File sample = new java.io.File(fm.getInternalImportDir(), "kh_node.ovpn");
        String validOvpn = "client\ndev tun\nproto tcp\nremote 203.0.113.80 443\n"
                + "resolv-retry infinite\nnobind\nauth-user-pass\n"
                + "<ca>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</ca>\n";
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(sample)) {
            fos.write(validOvpn.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        java.util.List<ImportedOvpnProfile> scanned = fm.scanImportedProfiles();
        assertFalse(scanned.isEmpty());
        ImportedOvpnProfile imported = scanned.get(0);
        assertTrue(imported.isValid());
        assertEquals(ImportedOvpnProfile.ValidationStatus.VALID, imported.getStatus());

        // Verify rename and delete
        assertTrue(fm.renameProfile(imported.getId(), "Angkor VIP"));
        ImportedOvpnProfile renamed = fm.getProfileById(imported.getId());
        assertEquals("Angkor VIP", renamed.getDisplayName());
        assertEquals("Angkor VIP.ovpn", renamed.getFileName());

        // Validate missing certificates detection
        FileManager.ValidationResult missingCert = FileManager.validateOvpnContent(
                context,
                "client\ndev tun\ntls-client\nremote 203.0.113.80 1194\n"
        );
        assertEquals(ImportedOvpnProfile.ValidationStatus.MISSING_CERTIFICATES, missingCert.status);

        // Validate invalid OVPN syntax detection
        FileManager.ValidationResult invalidSyntax = FileManager.validateOvpnContent(context, "not a valid ovpn file");
        assertEquals(ImportedOvpnProfile.ValidationStatus.INVALID_OVPN, invalidSyntax.status);

        // Temporary cleanup must preserve imported profile while clearing cache files
        java.io.File tempFile = new java.io.File(context.getCacheDir(), "stale_temp.log");
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tempFile)) {
            fos.write("temp".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        assertTrue(tempFile.exists());
        fm.clearTemporaryFiles();
        assertFalse(tempFile.exists());
        assertEquals(1, fm.scanImportedProfiles().size());

        // Delete profile cleanly
        assertTrue(fm.deleteProfile(imported.getId()));
        assertTrue(fm.scanImportedProfiles().isEmpty());
    }

    @Test
    public void testFreeServerManagerValidatesPublicConfigAndRetainsSearchableRelays() {
        FreeServerManager serverManager = FreeServerManager.getInstance(context);
        serverManager.clearCachedServerState();

        String caOnlyOvpn = "client\ndev tun\nproto udp\nremote 203.0.113.44 1195\n"
                + "resolv-retry infinite\nnobind\npersist-key\npersist-tun\n"
                + "<ca>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</ca>\n";
        assertTrue(serverManager.isValidOvpnConfig(caOnlyOvpn));
        assertFalse(serverManager.isValidOvpnConfig("not an ovpn profile"));

        String b64 = java.util.Base64.getEncoder().encodeToString(
                caOnlyOvpn.getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
        String csv = "*vpn_servers\n"
                + "#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64\n"
                + "public-vpn-test,203.0.113.44,500000,-,72000000,\"Japan, Tokyo\",JP,12,1000,100,1000,2weeks,Volunteer,, " + b64 + "\n"
                + "*\n";

        FreeServerManager.VpnGateParseResult parsed = FreeServerManager.parseVpnGateCsvDetailed(csv, context);
        assertTrue(parsed.csvHeaderFound);
        assertEquals(1, parsed.validServerCount);
        assertEquals(1, parsed.validOvpnCount);
        assertEquals("Japan, Tokyo", parsed.servers.get(0).getCountryName());
        assertEquals("203.0.113.44", parsed.servers.get(0).getIp());
        assertTrue(parsed.servers.get(0).isAvailable());
    }

    @Test
    public void testAllowFolderPermissionGrantCheckAndRevoke() {
        FileManager fm = FileManager.getInstance(context);
        fm.revokeFolderPermission();
        assertFalse(fm.hasFolderPermission());
        assertEquals("", fm.getAllowedFolderName());

        android.net.Uri treeUri = android.net.Uri.parse(
                "content://com.android.externalstorage.documents/tree/primary%3AAngkorVpn%2Fimport"
        );
        assertTrue(fm.grantFolderPermission(treeUri));
        assertEquals(treeUri.toString(), PreferencesManager.getInstance(context).getImportTreeUri());
        assertTrue(fm.hasFolderPermission());
        assertEquals("AngkorVpn/import", fm.getAllowedFolderName());

        fm.revokeFolderPermission();
        assertFalse(fm.hasFolderPermission());
        assertEquals("", PreferencesManager.getInstance(context).getImportTreeUri());
    }
}
