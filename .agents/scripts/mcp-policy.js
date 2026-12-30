export const SAFE_MCP_TOOLS = {
  "gemini-api_gemini-api-docs": new Set(["gemini_search_docs", "gemini_get_doc"]),
  "chrome-devtools": new Set([
    "list_pages",
    "take_snapshot",
    "take_screenshot",
    "list_console_messages",
    "list_network_requests",
    "get_console_message",
    "get_network_request",
    "get_css_styles",
  ]),
};

const HIGH_RISK_DEVTOOLS_TOOLS = new Set(["evaluate_script", "upload_file", "set_logpoints"]);
const LOCALHOST_HOSTNAMES = new Set(["localhost", "127.0.0.1", "[::1]", "::1"]);

function hasNonEmptyValue(val) {
  if (typeof val === "string") return val.trim().length > 0;
  return val !== undefined && val !== null && val !== false && val !== 0;
}

function findDevtoolsDangerousArgKey(args) {
  if (!args || typeof args !== "object") return null;
  for (const [key, val] of Object.entries(args)) {
    if (!hasNonEmptyValue(val)) continue;
    const lower = key.toLowerCase();
    if (lower === "initscript") return key;
    if (
      lower === "filepath" ||
      lower === "requestfilepath" ||
      lower === "responsefilepath" ||
      lower === "outputdirpath" ||
      lower.endsWith("filepath") ||
      lower.endsWith("dirpath") ||
      lower.endsWith("path")
    ) {
      return key;
    }
  }
  return null;
}

function isLocalhostUrl(rawUrl) {
  if (typeof rawUrl !== "string" || !rawUrl.trim()) return false;
  try {
    const parsed = new URL(rawUrl.trim());
    if (parsed.protocol !== "http:" && parsed.protocol !== "https:") return false;
    if (parsed.username || parsed.password) return false;
    return LOCALHOST_HOSTNAMES.has(parsed.hostname.toLowerCase());
  } catch {
    return false;
  }
}

export function evaluateMcpTool(input) {
  if (input.mcpArgsMalformed) {
    return {
      decision: "force_ask",
      reason: "⚠️ MCP Guard: call_mcp_tool Arguments JSON is malformed; requires explicit approval.",
    };
  }

  const server = typeof input.mcpServer === "string" ? input.mcpServer.trim() : "";
  const tool = typeof input.mcpTool === "string" ? input.mcpTool.trim() : "";
  if (!server || !tool) {
    return {
      decision: "force_ask",
      reason: "⚠️ MCP Guard: missing MCP server or tool name; requires explicit approval.",
    };
  }

  if (server === "chrome-devtools") {
    const dangerousKey = findDevtoolsDangerousArgKey(input.mcpArgs);
    if (dangerousKey) {
      return {
        decision: "force_ask",
        reason: `⚠️ MCP Guard: chrome-devtools.${tool} carries high-risk parameter "${dangerousKey}" (disk write or initScript); requires explicit approval.`,
      };
    }

    if (SAFE_MCP_TOOLS["chrome-devtools"].has(tool)) {
      return { decision: "allow", reason: "Read-only chrome-devtools MCP tool allowed" };
    }

    if (tool === "navigate_page" || tool === "new_page") {
      const rawUrl = input.mcpArgs ? input.mcpArgs.url : undefined;
      if (isLocalhostUrl(rawUrl)) {
        return { decision: "allow", reason: "Localhost chrome-devtools navigation allowed" };
      }
      return {
        decision: "force_ask",
        reason: `⚠️ MCP Guard: chrome-devtools.${tool} targets a non-localhost or invalid URL; requires explicit approval.`,
      };
    }

    if (HIGH_RISK_DEVTOOLS_TOOLS.has(tool)) {
      return {
        decision: "force_ask",
        reason: `⚠️ MCP Guard: chrome-devtools.${tool} executes arbitrary scripts or file uploads; requires explicit approval.`,
      };
    }

    return {
      decision: "ask",
      reason: `⚠️ MCP Guard: chrome-devtools.${tool} performs interactive browser actions.`,
    };
  }

  if (server === "gemini-api_gemini-api-docs") {
    if (SAFE_MCP_TOOLS["gemini-api_gemini-api-docs"].has(tool)) {
      return { decision: "allow", reason: "Read-only Gemini docs MCP tool allowed" };
    }
    return {
      decision: "force_ask",
      reason: `⚠️ MCP Guard: unlisted tool "${tool}" on ${server}; requires explicit approval.`,
    };
  }

  return {
    decision: "force_ask",
    reason: `⚠️ MCP Guard: unlisted MCP server "${server}" (${tool}); requires explicit approval.`,
  };
}
