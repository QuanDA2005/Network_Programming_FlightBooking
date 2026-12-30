param([switch]$Check, [int]$Port = 5050)
$ErrorActionPreference = 'Stop'
$root = Join-Path $env:USERPROFILE '.m2/repository/com/fasterxml/jackson/core'
$names = @('jackson-annotations','jackson-core','jackson-databind')
$jars = foreach($name in $names){
    $jar = Join-Path $root "$name/2.18.2/$name-2.18.2.jar"
    if(-not (Test-Path -LiteralPath $jar)){throw "Missing Jackson dependency: $jar"}
    $jar
}
$build = (New-Item -ItemType Directory -Force (Join-Path $PSScriptRoot 'build')).FullName
$env:TMP = $build
$env:TEMP = $build
$cp = (@($build) + $jars) -join ';'
& javac -encoding UTF-8 -cp $cp -d $build (Join-Path $PSScriptRoot 'AtbDemo.java')
if($LASTEXITCODE){throw 'Java build failed'}
& gcc -std=c11 -Wall -Wextra -finput-charset=UTF-8 -fexec-charset=UTF-8 (Join-Path $PSScriptRoot 'client.c') -o (Join-Path $build 'atb-client.exe') -lws2_32
if($LASTEXITCODE){throw 'C build failed'}
if($Check){ & python (Join-Path $PSScriptRoot 'check_demo.py') $cp }
else { & java -cp $cp AtbDemo $Port }
if($LASTEXITCODE){throw 'Demo failed'}
