param(
    [int]$Port = 8000,
    [double]$SimulationTick = 0.20,
    [double]$SimulationCooldown = 12.0,
    [switch]$NoSimulation,
    [switch]$NoBrowser
)

$ErrorActionPreference = "Stop"
Set-Location -LiteralPath $PSScriptRoot
$env:PYTHONUTF8 = "1"

$arguments = @(
    "-m", "backend.microsense_backend",
    "--port", "$Port",
    "--simulation-tick", "$SimulationTick",
    "--simulation-cooldown", "$SimulationCooldown"
)
if ($NoSimulation) { $arguments += "--no-simulation" }
if (-not $NoBrowser) { $arguments += "--open-browser" }

python @arguments

