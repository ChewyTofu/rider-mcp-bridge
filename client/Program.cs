using System.Text;
using System.Text.Json.Nodes;

// rider-mcp-bridge agent client. Platform-independent (net10.0).
// Reads the bridge state file to find the relay port, open projects, and
// the relay auth token, then calls the relay's /stream endpoint with an
// Authorization: Bearer header. Host and timeout come from arguments or
// environment; nothing is hardcoded, and the token is never printed.
// Timeout: default 300 seconds per request; change with --timeout-seconds.
internal static class Program
{
    private const int DefaultTimeoutSeconds = 300;

    private static async Task<int> Main(string[] args)
    {
        try
        {
            var opt = Options.Parse(args);
            using var client = new McpClient(opt.Endpoint, opt.TimeoutSeconds, opt.Token);
            await client.InitializeAsync();
            switch (opt.Command)
            {
                case "list-tools":
                    Console.WriteLine((await client.SendAsync("tools/list", new JsonObject())).ToJsonString());
                    return 0;
                case "call-tool":
                {
                    var arguments = JsonNode.Parse(await File.ReadAllTextAsync(opt.Required("arguments-file"))) as JsonObject
                        ?? throw new ArgumentException("arguments must be a JSON object");
                    if (opt.Project is not null && arguments["targetProjectPath"] is null)
                        arguments["targetProjectPath"] = opt.Project;
                    var result = await client.SendAsync("tools/call",
                        new JsonObject { ["name"] = opt.Required("name"), ["arguments"] = arguments });
                    Console.WriteLine(result.ToJsonString());
                    return result["isError"]?.GetValue<bool>() == true ? 1 : 0;
                }
                case "batch-call":
                {
                    var calls = JsonNode.Parse(await File.ReadAllTextAsync(opt.Required("calls-file")))
                        ?? throw new ArgumentException("calls file is empty");
                    var arguments = calls is JsonArray
                        ? new JsonObject { ["calls"] = calls }
                        : calls as JsonObject ?? throw new ArgumentException("calls must be a JSON array or object");
                    if (opt.Project is not null && arguments["targetProjectPath"] is null)
                        arguments["targetProjectPath"] = opt.Project;
                    var result = await client.SendAsync("tools/call",
                        new JsonObject { ["name"] = "batch_call", ["arguments"] = arguments });
                    Console.WriteLine(result.ToJsonString());
                    return result["isError"]?.GetValue<bool>() == true ? 1 : 0;
                }
                default:
                    Console.Error.WriteLine(Usage);
                    return 2;
            }
        }
        catch (Exception ex)
        {
            Console.Error.WriteLine($"error: {ex.Message}");
            return 1;
        }
    }

    private const string Usage = """
        Usage: RiderMcpClient [global options] <command> [command options]
        Global options:
          --state-file <file>       bridge state file (rider-mcp-bridge-<instance>.txt); gives relay port, projects, and auth token
          --host <host>             host running Rider (or env RIDER_MCP_HOST); required with --state-file
          --port <n>                relay port directly, instead of --state-file
          --endpoint <url>          full relay endpoint, instead of host/port/state file
                                    (with --port/--endpoint and no state file, the token comes from env RIDER_MCP_TOKEN)
          --project <path>          target project path (must be open in Rider; see state file project= lines)
          --timeout-seconds <n>     per-request timeout (default 300)
        Commands:
          list-tools
          call-tool --name <tool> --arguments-file <json>
          batch-call --calls-file <json>   batch_call tool; file is a calls array or batch_call arguments object
        """;

    private sealed class Options
    {
        public string Command = "";
        public string Endpoint = "";
        public string? Project;
        public string? Token;
        public int TimeoutSeconds = DefaultTimeoutSeconds;
        private readonly Dictionary<string, string> _values = new();

        public string Required(string name) =>
            _values.TryGetValue(name, out var v) ? v : throw new ArgumentException($"--{name} is required");

        public static Options Parse(string[] args)
        {
            var opt = new Options();
            string? stateFile = null, host = null, port = null;
            for (var i = 0; i < args.Length; i++)
            {
                var a = args[i];
                if (!a.StartsWith("--"))
                {
                    if (opt.Command.Length > 0) throw new ArgumentException($"unexpected argument: {a}");
                    opt.Command = a;
                    continue;
                }
                var name = a[2..];
                if (i + 1 >= args.Length) throw new ArgumentException($"--{name} needs a value");
                var value = args[++i];
                switch (name)
                {
                    case "state-file": stateFile = value; break;
                    case "host": host = value; break;
                    case "port": port = value; break;
                    case "endpoint": opt.Endpoint = value; break;
                    case "project": opt.Project = value; break;
                    case "timeout-seconds": opt.TimeoutSeconds = int.Parse(value); break;
                    default: opt._values[name] = value; break;
                }
            }
            if (opt.TimeoutSeconds <= 0)
                throw new ArgumentException("--timeout-seconds must be positive");
            // The state file is read even with --endpoint/--port: it is the
            // instance-specific source of the auth token, so a rotated token
            // is picked up by re-reading the file on every run.
            if (stateFile is not null)
            {
                var state = ReadStateFile(stateFile);
                if (state.Port == "stopped" && opt.Endpoint.Length == 0 && port is null)
                    throw new ArgumentException(
                        "relay is stopped (state file port=stopped); start it via the start signal file first");
                port ??= state.Port;
                opt.Token = state.Token;
                if (opt.Project is not null && state.Projects.Count > 0 &&
                    !state.Projects.Contains(opt.Project.Replace('\\', '/')))
                    throw new ArgumentException(
                        $"project is not open in this Rider instance: {opt.Project} (open: {string.Join(", ", state.Projects)})");
            }
            // Without a state file token, fall back to the environment.
            // There is deliberately no --token argument: command lines end
            // up in logs and shell history.
            opt.Token ??= Environment.GetEnvironmentVariable("RIDER_MCP_TOKEN");
            if (opt.Endpoint.Length > 0) return opt;
            host ??= Environment.GetEnvironmentVariable("RIDER_MCP_HOST");
            if (host is null || port is null)
                throw new ArgumentException("--endpoint, or --host with --state-file/--port, is required");
            opt.Endpoint = $"http://{host}:{port}/stream";
            return opt;
        }

        private sealed record State(string? Port, string? Token, List<string> Projects);

        private static State ReadStateFile(string path)
        {
            string? port = null, token = null;
            var projects = new List<string>();
            foreach (var line in File.ReadAllLines(path))
            {
                var eq = line.IndexOf('=');
                if (eq < 0) continue;
                var key = line[..eq].Trim();
                var value = line[(eq + 1)..].Trim();
                if (key == "port") port = value;
                else if (key == "token") token = value.Length > 0 ? value : null;
                else if (key == "project") projects.Add(value.Replace('\\', '/'));
            }
            return new State(port, token, projects);
        }
    }
}

internal sealed class McpClient : IDisposable
{
    private readonly HttpClient _http;
    private readonly Uri _endpoint;
    private readonly string? _token;
    private string? _session;
    private string _protocol = "2025-11-25";
    private int _sequence;

    public McpClient(string endpoint, int timeoutSeconds, string? token)
    {
        _endpoint = new Uri(endpoint);
        _token = token;
        _http = new HttpClient(new HttpClientHandler { AllowAutoRedirect = false })
        {
            Timeout = TimeSpan.FromSeconds(timeoutSeconds),
        };
    }

    public void Dispose() => _http.Dispose();

    public async Task InitializeAsync()
    {
        var result = await SendAsync("initialize", new JsonObject
        {
            ["protocolVersion"] = _protocol,
            ["capabilities"] = new JsonObject(),
            ["clientInfo"] = new JsonObject { ["name"] = "rider-mcp-bridge-client", ["version"] = "1" },
        });
        _protocol = result["protocolVersion"]?.GetValue<string>() ?? _protocol;
        await SendAsync("notifications/initialized", new JsonObject(), notification: true);
    }

    public async Task<JsonObject> SendAsync(string method, JsonObject parameters, bool notification = false)
    {
        var body = new JsonObject { ["jsonrpc"] = "2.0", ["method"] = method, ["params"] = parameters };
        var id = notification ? (int?)null : ++_sequence;
        if (id is not null) body["id"] = id.Value;
        using var request = new HttpRequestMessage(HttpMethod.Post, _endpoint)
        {
            Content = new StringContent(body.ToJsonString(), Encoding.UTF8, "application/json"),
        };
        request.Headers.Accept.ParseAdd("application/json, text/event-stream");
        if (_token is not null)
            request.Headers.TryAddWithoutValidation("Authorization", $"Bearer {_token}");
        request.Headers.TryAddWithoutValidation("MCP-Protocol-Version", _protocol);
        if (_session is not null) request.Headers.TryAddWithoutValidation("Mcp-Session-Id", _session);
        using var response = await _http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead);
        if (response.Headers.TryGetValues("Mcp-Session-Id", out var sessions))
            _session = sessions.First();
        if (notification)
        {
            if ((int)response.StatusCode != 202)
                throw new InvalidOperationException($"notification rejected: HTTP {(int)response.StatusCode}");
            return new JsonObject();
        }
        if ((int)response.StatusCode == 401)
            throw new InvalidOperationException(_token is null
                ? "relay rejected the request with HTTP 401: no auth token was sent; pass --state-file so the token= line is read, or set env RIDER_MCP_TOKEN"
                : "relay rejected the request with HTTP 401: the auth token does not match; re-read the current state file (the token rotates on every relay start)");
        if (!response.IsSuccessStatusCode)
            throw new InvalidOperationException($"MCP returned HTTP {(int)response.StatusCode}; not replayed");
        var media = response.Content.Headers.ContentType?.MediaType;
        if (media == "application/json")
            return Decode(await response.Content.ReadAsStringAsync(), id!.Value)
                   ?? throw new InvalidOperationException("MCP returned the wrong request ID");
        if (media != "text/event-stream")
            throw new InvalidOperationException($"unsupported content type: {media}");
        using var reader = new StreamReader(await response.Content.ReadAsStreamAsync());
        var data = new StringBuilder();
        while (await reader.ReadLineAsync() is { } line)
        {
            if (line.StartsWith("data:")) data.AppendLine(line[5..].TrimStart());
            else if (line.Length == 0 && data.Length > 0)
            {
                var result = Decode(data.ToString(), id!.Value);
                data.Clear();
                if (result is not null) return result;
            }
        }
        throw new InvalidOperationException("event stream ended before the matching result");
    }

    private static JsonObject? Decode(string payload, int requestId)
    {
        var message = JsonNode.Parse(payload) as JsonObject
            ?? throw new InvalidOperationException("invalid JSON-RPC message");
        if (message["id"]?.GetValue<int>() != requestId) return null;
        if (message["error"] is { } error)
            throw new InvalidOperationException($"MCP error: {error.ToJsonString()}");
        return message["result"] as JsonObject
            ?? throw new InvalidOperationException("MCP returned no result object");
    }
}
