import { describe, expect, it } from "vitest";
import { buildWebSocketUrl, normalizeBaseUrl, parsePairingLink } from "./pairing";

describe("pairing helpers", () => {
  it("normalizes base URLs consistently", () => {
    expect(normalizeBaseUrl("100.120.121.32:3888")).toBe("http://100.120.121.32:3888");
    expect(normalizeBaseUrl("http://192.168.1.141:3888///")).toBe("http://192.168.1.141:3888");
    expect(normalizeBaseUrl("https://apsis.example.com/")).toBe("https://apsis.example.com");
    expect(normalizeBaseUrl("   ")).toBe("");
  });

  it("parses keycode:// and apsis:// pairing deep links", () => {
    const parsed = parsePairingLink(
      "keycode://pair?url=http%3A%2F%2F100.120.121.32%3A3888&code=4_0E-HXLKPAC",
    );
    expect(parsed).toEqual({
      url: "http://100.120.121.32:3888",
      code: "4_0E-HXLKPAC",
    });

    const parsedApsis = parsePairingLink(
      "apsis://pair?url=https%3A%2F%2Fhost.ts.net%3A3888%2F&code=ABCD-1234",
    );
    expect(parsedApsis).toEqual({
      url: "https://host.ts.net:3888",
      code: "ABCD-1234",
    });

    expect(parsePairingLink("https://example.com")).toBeNull();
    expect(parsePairingLink("keycode://pair?url=http://127.0.0.1:3888")).toBeNull();
  });

  it("builds authenticated WebSocket URLs for http and https", () => {
    expect(buildWebSocketUrl("http://100.120.121.32:3888/", "tok+1/2")).toBe(
      "ws://100.120.121.32:3888/ws?token=tok%2B1%2F2",
    );
    expect(buildWebSocketUrl("https://apsis.example.com", "abc")).toBe(
      "wss://apsis.example.com/ws?token=abc",
    );
  });
});
