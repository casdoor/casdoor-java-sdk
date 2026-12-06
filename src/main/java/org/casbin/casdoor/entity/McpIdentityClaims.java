// Copyright 2026 The Casdoor Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.casbin.casdoor.entity;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.util.List;

/**
 * McpIdentityClaims are the claims of the identity token that the Casdoor MCP gateway attaches to the requests
 * it forwards to an MCP server.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class McpIdentityClaims implements Serializable {
    public String iss;
    public String sub;
    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    public List<String> aud;
    public long iat;
    public long nbf;
    public long exp;
    public String jti;
    public String tokenType;
    @JsonProperty("mcp_server")
    public String mcpServer;
    @JsonProperty("trace_id")
    public String traceId;
    public String tool;
    public String azp;
    public String agent;
    public ActClaim act;

    public String owner;
    public String name;
    @JsonProperty("preferred_username")
    public String preferredUsername;
    public String displayName;
    public String email;
    public List<String> groups;
    public List<String> roles;

    public McpIdentityClaims() {
    }
}
