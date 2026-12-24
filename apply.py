"""Apply to a fresh checkout of patterniha/PattNG at the revision in android.yml."""
import shutil
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(sys.argv[1]).resolve() / 'V2rayNG/app'
main = root/'src/main'
src = main/'java/com/v2ray/ang'
brand = Path(__file__).resolve().parent/'brand'
shutil.copytree(brand, src/'brand', dirs_exist_ok=True)

def replace(path, before, after):
    data = path.read_text()
    if data.count(before) != 1:
        raise ValueError(f'Upstream mismatch at {path}, expected one {before!r}')
    path.write_text(data.replace(before,after))

replace(root/'build.gradle.kts','"com.patterniha.pattng"','"com.vmessprotocol.app"')
replace(root/'build.gradle.kts','"PattNG_${versionName}', '"vmessprotocol_${versionName}')
replace(main/'res/values/strings.xml','name="app_name" translatable="false">PattNG<',
        'name="app_name" translatable="false">vmessprotocol<')
replace(src/'handler/AngConfigManager.kt','private fun parseConfig(', 'internal fun parseConfig(')
home = src/'ui/mobile/main/MainActivity.kt'
replace(home,'MainContent(mainViewModel, ::handleMainAction, ::navigateTo)','com.v2ray.ang.brand.Home(this)')
replace(home,'val destination = televisionDestination()', 'val destination: android.content.Intent? = null')
vpn = src/'service/CoreVpnService.kt'
replace(vpn,'        if (!tryLockStart()) {','''        if (!com.v2ray.ang.brand.Membership.allowed()) {
            stopAllService()
            return START_NOT_STICKY
        }
        if (!tryLockStart()) {''')
replace(vpn,'        RootLanSharing.startClientSharing(this)',
        '        com.v2ray.ang.brand.Guard.begin { stopAllService() }')
replace(vpn,'private fun stopAllService(isForced: Boolean = true) {',
        '''private fun stopAllService(isForced: Boolean = true) {
        com.v2ray.ang.brand.Guard.end()''')

android = 'http://schemas.android.com/apk/res/android'
ET.register_namespace('android',android)
ET.register_namespace('tools','http://schemas.android.com/tools')
a = '{'+android+'}'
path = main/'AndroidManifest.xml'
tree = ET.parse(path)
app = tree.find('application')
app.set(a+'allowBackup','false')
for e in list(app):
    name = e.get(a+'name','')
    if e.tag == 'activity' and name.startswith('.'):
        if name == '.ui.mobile.ScannerActivity':
            e.set(a+'exported','false')
        elif name != '.ui.mobile.main.MainActivity':
            app.remove(e)
        else:
            for meta in e.findall('meta-data'):
                e.remove(meta)
    elif name.startswith('.receiver.') or name in {
        '.service.QSTileService','.service.CoreRootService','.service.CoreProxyOnlyService',
        '.service.SubscriptionUpdateService','.service.CoreTestService'}:
        app.remove(e)
assert [e.get(a+'name') for e in app.findall('activity') if e.get(a+'exported')=='true']==['.ui.mobile.main.MainActivity']


# Use adaptive icons on every supported Android version (minSdk 29).
art = brand.parent/'artwork'
res = main/'res'
for folder in ['drawable','mipmap-anydpi','values']:
    (res/folder).mkdir(exist_ok=True)
for icon in ['ic_vmess','ic_vmess_mono']:
    shutil.copyfile(art/f'{icon}.xml',res/f'drawable/{icon}.xml')
(res/'values/vmess_brand.xml').write_text(
    '<resources><color name="vmess_indigo">#29389C</color></resources>\n')
for icon in ['ic_launcher','ic_launcher_round']:
    for old in res.glob(f'mipmap*/{icon}.*'):
        old.unlink()
    shutil.copyfile(art/'ic_launcher.xml',res/f'mipmap-anydpi/{icon}.xml')
app.set(a+'icon','@mipmap/ic_launcher')
app.set(a+'roundIcon','@mipmap/ic_launcher_round')
app.attrib.pop(a+'banner',None)
tree.write(path,encoding='utf-8',xml_declaration=True)
replace(root/'build.gradle.kts','versionCode = 768','versionCode = 772')
(main/'assets').mkdir(exist_ok=True)
shutil.copyfile(brand.parent/'control/settings.json',main/'assets/defaults.json')
ET.SubElement(tree.getroot(),'uses-permission',{a+'name':'android.permission.REQUEST_INSTALL_PACKAGES'})
# Give only the system installer temporary access to the verified APK.
provider=ET.SubElement(app,'provider',{a+'name':'.brand.UpgradeProvider',a+'authorities':'${applicationId}.upgrades',a+'exported':'false',a+'grantUriPermissions':'true'})
ET.SubElement(provider,'meta-data',{a+'name':'android.support.FILE_PROVIDER_PATHS',a+'resource':'@xml/upgrade_paths'})
(res/'xml').mkdir(exist_ok=True)
(res/'xml/upgrade_paths.xml').write_text('<paths><cache-path name="upgrades" path="upgrades/"/></paths>')
tree.write(path,encoding='utf-8',xml_declaration=True)

for xml in root.glob('src/*/res/values*/*.xml'):
    lines = xml.read_text().splitlines(keepends=True)
    if any('PattNG' in line for line in lines):
        xml.write_text(''.join(line.replace('PattNG','vmessprotocol')
            if 'name="app_name"' in line or 'name="notification_channel' in line else line
            for line in lines))
scanner=src/'ui/mobile/ScannerActivity.kt'
replace(scanner,'        observeViewModel()\n        startScan()', '''        observeViewModel()
        if (intent.getBooleanExtra("gallery",false)) {
            if (savedInstanceState==null) showFileChooser()
        } else startScan()''')
replace(scanner,'if (uri != null) viewModel.decodeQrCodeFromUri(uri, contentResolver)',
        'if (uri != null) viewModel.decodeQrCodeFromUri(uri, contentResolver) else finish()')
core=src/'core/CoreServiceManager.kt'
# Guard owns reset-on-read outbound counters, including when the screen is off.
data=core.read_text()
assert data.count('NotificationManager.startSpeedNotification()')==2
core.write_text(data.replace('NotificationManager.startSpeedNotification()', 'Unit'))
anchor='fun getRunningServerName() = currentConfig?.remarks.orEmpty()'
replace(core,anchor,anchor+'''
    private val vmStatsLock = Any()
    fun vmTraffic() = synchronized(vmStatsLock) {
        if (isReloading) emptyList() else queryAllOutboundTrafficStats()
    }
    fun vmWarp() = currentConfig?.configType == com.v2ray.ang.enums.EConfigType.AETHER
    fun vmDelay(): Long {
        if (!isRunning() || isReloading) return 0L
        for (fallback in listOf(false,true)) {
            val ms = runCatching { coreController.measureDelay(SettingsManager.getDelayTestUrl(fallback)) }.getOrNull()
            if (ms != null && ms > 0L) return ms
        }
        return -1L
    }
    fun vmRecover() {
        val monitor = networkMonitor ?: return
        if (com.v2ray.ang.brand.Guard.running() && com.v2ray.ang.brand.Membership.allowed() &&
            !isReloading) monitor.vmRetry()
    }
''')
replace(vpn,'        if (!tryLockStart()) {','''        com.v2ray.ang.handler.MmkvManager.encodeSettings(com.v2ray.ang.AppConfig.PREF_SPEED_ENABLED,true)
        if (!tryLockStart()) {''')

monitor=src/'service/NetworkMonitor.kt'
replace(monitor,'    private fun scheduleHandover(network: Network) {','''    fun vmRetry() {
        gate.runClaimed({ claimHandover(this) }) { onHandover(this) }
    }

    private fun scheduleHandover(network: Network) {''')
core.write_text(core.read_text().replace('coreController.stopLoop()',
    'synchronized(vmStatsLock) { coreController.stopLoop() }'))
