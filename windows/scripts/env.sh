# Инструменты сборки.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")/.." && pwd)"
# Нет своего SDK — берём тот, что стоит в системе.
[ -x "$ROOT/.tools/dotnet/dotnet" ] && export DOTNET_ROOT="$ROOT/.tools/dotnet" PATH="$ROOT/.tools/dotnet:$PATH"
export DOTNET_CLI_HOME="$ROOT/.tools" DOTNET_CLI_TELEMETRY_OPTOUT=1 DOTNET_NOLOGO=1 DOTNET_CLI_UI_LANGUAGE=en
