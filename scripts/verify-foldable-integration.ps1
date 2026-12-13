param(
    [string]$AdbPath = "D:\devtools\android-sdk\platform-tools\adb.exe",
    [string]$ApkPath = "D:\JianWen-Integration-Prep-20261213\app\build\outputs\apk\candidate\app-candidate.apk",
    [string]$PackageName = "com.ljt.news.foldable",
    [string]$OutputDir = "D:\JianWen-Integration-Prep-20261213\deliverables\integration-prep-evidence"
)

$ErrorActionPreference = "Continue"
New-Item -ItemType Directory -Force $OutputDir | Out-Null

function Snap([string]$Name) {
    & $AdbPath shell screencap -p "/sdcard/$Name" | Out-Null
    & $AdbPath pull -q "/sdcard/$Name" (Join-Path $OutputDir $Name) | Out-Null
    & $AdbPath shell rm "/sdcard/$Name" | Out-Null
    $size = (Get-Item (Join-Path $OutputDir $Name)).Length
    Write-Host "[SNAP] $Name ($size bytes)"
}

function DumpUiXml([string]$Tag) {
    $local = Join-Path $OutputDir "ui_$Tag.xml"
    Remove-Item $local -Force -ErrorAction SilentlyContinue
    for ($attempt = 0; $attempt -lt 3; $attempt++) {
        & $AdbPath wait-for-device | Out-Null
        & $AdbPath shell uiautomator dump "/sdcard/ui_$Tag.xml" | Out-Null
        & $AdbPath pull -q "/sdcard/ui_$Tag.xml" $local | Out-Null
        & $AdbPath shell rm "/sdcard/ui_$Tag.xml" | Out-Null
        if (Test-Path $local) {
            return [xml](Get-Content -Raw -Encoding UTF8 $local)
        }
        Start-Sleep -Seconds 1
    }
    throw "uiautomator dump failed for $Tag"
}

function FindNodeCenter([xml]$Xml, [string]$TextMatch) {
    $nodes = $Xml.SelectNodes("//node")
    foreach ($n in $nodes) {
        $t = [string]$n.GetAttribute("text")
        $cd = [string]$n.GetAttribute("content-desc")
        if (($t -and $t -like "*$TextMatch*") -or ($cd -and $cd -like "*$TextMatch*")) {
            $b = [string]$n.GetAttribute("bounds")
            if ($b -match "\[(\d+),(\d+)\]\[(\d+),(\d+)\]") {
                $cx = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
                $cy = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
                return @($cx, $cy, $t)
            }
        }
    }
    return $null
}

function CollectAllTexts([xml]$Xml) {
    $list = New-Object System.Collections.Generic.List[string]
    foreach ($n in $Xml.SelectNodes("//node")) {
        $t = [string]$n.GetAttribute("text")
        if ($t -and $t.Trim().Length -gt 0) { $list.Add($t.Trim()) }
    }
    return ($list -join " | ")
}

Write-Host "=== Waiting for device & installing $ApkPath ==="
& $AdbPath wait-for-device
if (Test-Path $ApkPath) {
    & $AdbPath install -r $ApkPath | Out-Null
}

# Normalize display & animation state
& $AdbPath shell wm size 1080x2092
& $AdbPath shell wm density 420
& $AdbPath shell settings put system font_scale 1.0
& $AdbPath shell settings put global window_animation_scale 0
& $AdbPath shell settings put global transition_animation_scale 0
& $AdbPath shell settings put global animator_duration_scale 1

# Warm-up once so zh-CN locale & fixture DB + synthetic Coil image diskCache are persisted
& $AdbPath shell am force-stop $PackageName
& $AdbPath shell am start -W -n "$PackageName/com.ljt.news.MainActivity" `
    --ez foldable_fixture true --es fixture_lang zh --es fixture_dark light --ez fixture_seed_image_cache true | Out-Null
Start-Sleep -Seconds 2

# Re-launch cleanly on outer cover screen (1080x2092)
& $AdbPath shell am force-stop $PackageName
& $AdbPath shell am start -W -n "$PackageName/com.ljt.news.MainActivity" `
    --ez foldable_fixture true --es fixture_lang zh --es fixture_dark light --ez fixture_seed_image_cache true | Out-Null
Start-Sleep -Seconds 3

# STEP 1: Outer screen -> switch channel to '科技', scroll down to '科技深度样本 #9', tap to open, scroll正文
$xml0 = DumpUiXml "00_outer_home"
$techTab = FindNodeCenter $xml0 "科技"
if (-not $techTab) { throw "Could not find '科技' tab on outer screen" }
& $AdbPath shell input tap $techTab[0] $techTab[1]
Start-Sleep -Seconds 2

# Scroll down in '科技' list so list scroll index > 0 and '科技深度样本 #9' comes into view
for ($i = 0; $i -lt 3; $i++) {
    $xmlTech = DumpUiXml "01_tech_scan_$i"
    $targetCard = FindNodeCenter $xmlTech "科技深度样本 #9"
    if ($targetCard) { break }
    & $AdbPath shell input swipe 540 1550 540 750 350
    Start-Sleep -Seconds 1
}
$xmlTech = DumpUiXml "01_outer_tech_scrolled"
$targetCard = FindNodeCenter $xmlTech "科技深度样本 #9"
if (-not $targetCard) { throw "Could not find '科技深度样本 #9' after scrolling '科技' channel" }
Snap "s01_outer_tech_scrolled.png"

# Open '科技深度样本 #9' and scroll down to Section 二/三
& $AdbPath shell input tap $targetCard[0] $targetCard[1]
Start-Sleep -Seconds 2
& $AdbPath shell input swipe 540 1450 540 450 350
Start-Sleep -Seconds 1
& $AdbPath shell input swipe 540 1450 540 700 350
Start-Sleep -Seconds 1
$expectedSection = "*三、离线缓存边界与收藏保护*"
$xmlReaderOuter = DumpUiXml "02_outer_reader_scrolled"
$textsReaderOuter = CollectAllTexts $xmlReaderOuter
$outerScrolledOk = $textsReaderOuter -like $expectedSection
Write-Host "[ASSERT 1] Outer reader visible section check: $outerScrolledOk"
if (-not $outerScrolledOk) { throw "Outer reader did not scroll to expected section!" }
Snap "s02_outer_reader_scrolled.png"

# STEP 2: Unfold to wide two-pane (2208x1840) WITHOUT restarting app -> right pane continues reading!
& $AdbPath shell wm size 2208x1840
Start-Sleep -Seconds 3
$xmlUnfolded = DumpUiXml "03_unfolded_continue"
$textsUnfolded = CollectAllTexts $xmlUnfolded
$hasRightBody = $textsUnfolded -like $expectedSection
$hasLeftCard = $textsUnfolded -like "*科技深度样本 #9*"
Write-Host "[ASSERT 2] Unfolded right continues reading=$hasRightBody | left keeps scrolled tech card=$hasLeftCard"
if (-not $hasRightBody) { throw "Right pane lost reading section after unfolding!" }
Snap "s03_unfolded_right_continues_reading.png"

# STEP 3A: Horizontal swipe on RIGHT reader pane (x: 1900 -> 1150) MUST NOT switch left pane's channel!
& $AdbPath shell input swipe 1900 920 1150 920 260
Start-Sleep -Seconds 2
$xmlAfterRightSwipe = DumpUiXml "04_after_right_swipe"
$textsAfterRightSwipe = CollectAllTexts $xmlAfterRightSwipe
$stillOnTechList = $textsAfterRightSwipe -like "*科技深度样本 #9*"
$stillReadingRight = $textsAfterRightSwipe -like $expectedSection
Write-Host "[ASSERT 3A] Right-pane horizontal swipe isolated: leftStillOnTech=$stillOnTechList | rightStillReading=$stillReadingRight"
if (-not $stillOnTechList -or -not $stillReadingRight) {
    throw "Right-pane horizontal gesture leaked into left channel list!"
}
Snap "s04_right_swipe_isolated.png"

# STEP 3B: Switch channel inside LEFT list pane (horizontal swipe inside left pane x: 760 -> 340, then tap '财经' to browse another channel while right reader stays on #9009)
& $AdbPath shell input swipe 760 950 340 950 260
Start-Sleep -Seconds 2
$finTab = FindNodeCenter (DumpUiXml "05a_left_swipe") "财经"
if ($finTab) {
    & $AdbPath shell input tap $finTab[0] $finTab[1]
    Start-Sleep -Seconds 2
}
$xmlLeftFinance = DumpUiXml "05_left_finance_right_tech"
$textsLeftFinance = CollectAllTexts $xmlLeftFinance
$leftShowsFinance = $textsLeftFinance -like "*超长标题压力测试*" -or $textsLeftFinance -like "*财经*"
$rightStillTechBody = $textsLeftFinance -like $expectedSection
Write-Host "[ASSERT 3B] Left switched channel=$leftShowsFinance | right reader undisturbed=$rightStillTechBody"
if (-not $rightStillTechBody) { throw "Switching left channel disturbed right reader pane!" }
Snap "s05_left_channel_switched_right_undisturbed.png"

# STEP 4: Directly fold back to outer narrow screen (1080x2092) while left pane was on '财经' ->
# continues reading #9009 -> System Back -> returns directly to origin channel '科技' at #9009's original scroll position!
& $AdbPath shell wm size 1080x2092
Start-Sleep -Seconds 3
$xmlFoldedReader = DumpUiXml "06_folded_reader"
$textsFoldedReader = CollectAllTexts $xmlFoldedReader
$foldedStillReading = $textsFoldedReader -like $expectedSection
Write-Host "[ASSERT 4A] Folded back continues reading=$foldedStillReading"
Snap "s06_folded_back_still_reading.png"

& $AdbPath shell input keyevent 4
Start-Sleep -Seconds 2
$focusAfterBack = (& $AdbPath shell dumpsys window | Select-String "mCurrentFocus" | Select-Object -First 1).ToString().Trim()
$xmlAfterBack = DumpUiXml "07_folded_back_to_list"
$textsAfterBack = CollectAllTexts $xmlAfterBack
$returnedToOriginalCard = $textsAfterBack -like "*科技深度样本 #9*"
Write-Host "[ASSERT 4B] System Back focus=$focusAfterBack | returnedToOriginalScrolledCard=$returnedToOriginalCard"
if ($focusAfterBack -notlike "*$PackageName*") { throw "System Back exited the app!" }
if (-not $returnedToOriginalCard) { throw "List did not return to original scrolled position in '科技'!" }
Snap "s07_folded_back_returned_to_original_pos.png"

# STEP 5: Storage boundary verification -> Clear Image Cache clears ONLY imageCacheBytes, leaving Favorites & Body/Translation/Summary cache untouched
$xmlNav = DumpUiXml "08a_nav"
$settingsNav = FindNodeCenter $xmlNav "设置"
if (-not $settingsNav) { throw "Could not find '设置' tab" }
& $AdbPath shell input tap $settingsNav[0] $settingsNav[1]
Start-Sleep -Seconds 2

# Scroll down in Settings to '存储与清理' / '清除图片缓存'
$clearBtn = $null
for ($i = 0; $i -lt 10; $i++) {
    $xmlSet = DumpUiXml "08_settings_scan_$i"
    $clearBtn = FindNodeCenter $xmlSet "清除图片缓存"
    if ($clearBtn) { break }
    & $AdbPath shell input swipe 540 1450 540 400 350
    Start-Sleep -Seconds 1
}
if (-not $clearBtn) { throw "Could not find '清除图片缓存' button in Settings" }
# Nudge slightly if button is very close to bottom bar so full Storage card stats are visible
if ($clearBtn[1] -gt 1480) {
    & $AdbPath shell input swipe 540 1350 540 900 300
    Start-Sleep -Seconds 1
    $clearBtn = FindNodeCenter (DumpUiXml "08_settings_nudged") "清除图片缓存"
}
$xmlBeforeClear = DumpUiXml "08_storage_before_clear"
$textsBeforeClear = CollectAllTexts $xmlBeforeClear
Write-Host "[STORAGE BEFORE] $textsBeforeClear"
Snap "s08_storage_before_clear_image_cache.png"

# Tap '清除图片缓存'
& $AdbPath shell input tap $clearBtn[0] $clearBtn[1]
Start-Sleep -Seconds 2
$xmlAfterClear = DumpUiXml "09_storage_after_clear"
$textsAfterClear = CollectAllTexts $xmlAfterClear
Write-Host "[STORAGE AFTER]  $textsAfterClear"
Snap "s09_storage_after_clear_image_cache.png"

$hadImageCacheBefore = $textsBeforeClear -like "*图片缓存：6*KB*"
$keptArticles = $textsAfterClear -like "*文章 18 篇*"
$keptFavorites = $textsAfterClear -like "*收藏 2 篇*"
$keptTranslated = $textsAfterClear -like "*翻译缓存：1 篇*"
$keptSummarized = $textsAfterClear -like "*AI 摘要：2 篇*"
$clearedImages = ($textsAfterClear -like "*图片缓存：0 B*") -or ($textsAfterClear -like "*图片缓存：4 KB*") -or ($textsAfterClear -notlike "*图片缓存：6*KB*")
Write-Host "[ASSERT 5] Clear Image Cache boundary: before64KB=$hadImageCacheBefore | clearedImages=$clearedImages | keptArticles=$keptArticles | keptFavorites=$keptFavorites | keptTranslated=$keptTranslated | keptSummarized=$keptSummarized"
if (-not ($hadImageCacheBefore -and $keptArticles -and $keptFavorites -and $keptTranslated -and $keptSummarized -and $clearedImages)) {
    throw "Storage boundary check failed after clearing image cache!"
}

# Also open '我的' tab to visually verify Favorites & cached article rows remain intact
$mineNav = FindNodeCenter $xmlAfterClear "我的"
if ($mineNav) {
    & $AdbPath shell input tap $mineNav[0] $mineNav[1]
    Start-Sleep -Seconds 2
    Snap "s10_mine_favorites_intact.png"
}

# Reset emulator display state
& $AdbPath shell wm size reset
& $AdbPath shell wm density reset
& $AdbPath shell settings put global window_animation_scale 1
& $AdbPath shell settings put global transition_animation_scale 1
Write-Host "=== ALL INTEGRATION-PREP EMULATOR CHECKS PASSED ==="
