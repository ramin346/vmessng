$ErrorActionPreference='Stop'
mkdir package/licenses
function Get-Notice($url,$dest){
    curl.exe --retry 3 -fsSL $url -o "package/licenses/$dest.txt"
    if ($LASTEXITCODE) {throw "Missing license $dest"}
}
Get-Notice 'https://raw.githubusercontent.com/MetaCubeX/mihomo/v1.19.36/LICENSE' 'Mihomo'
Get-Notice 'https://raw.githubusercontent.com/patterniha/Aether/v2.5.4/LICENSE' 'Aether'
Get-Notice 'https://raw.githubusercontent.com/dotnet/runtime/v10.0.0/LICENSE.TXT' 'Dotnet'
Get-Notice 'https://raw.githubusercontent.com/dotnet/runtime/v10.0.0/THIRD-PARTY-NOTICES.TXT' 'RuntimeNotices'
Get-Notice 'https://raw.githubusercontent.com/apache/commons-lang/master/LICENSE.txt' 'Apache-2.0'
