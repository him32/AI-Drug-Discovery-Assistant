package org.example.springai.configuration;

import org.example.springai.component.SessionStore;
import org.example.springai.model.SessionContext;
import org.example.springai.services.DownloadService;
import org.example.springai.services.PythonService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

@Component
public class ToolsConfig {

    private final PythonService pythonService;
    private final SessionStore sessionStore;
    private final DownloadService downloadService;
    private final ObjectMapper mapper = new ObjectMapper();

    public ToolsConfig(PythonService pythonService, SessionStore sessionStore, DownloadService downloadService) {
        this.pythonService = pythonService;
        this.sessionStore = sessionStore;
        this.downloadService=downloadService;
    }







    @Tool(description = "Prepare receptor from PDB ID. Downloads, cleans, and generates a download link.")
    public String prepareReceptor(@ToolParam(description = "4-character PDB ID") String pdbId) {
        String sessionId = SessionContext.getSessionId();
        String result = pythonService.run("prepare_receptor.py", "{ \"pdbId\": \"" + pdbId + "\" }");

        try {
            Map<String, Object> res = mapper.readValue(result, Map.class);
            if ("error".equals(res.get("status"))) return "❌ Failed: " + res.get("message");

            // 1. Save state
            String path = (String) res.get("path");
            sessionStore.getSession(sessionId).put("receptorPath", path);
            sessionStore.getSession(sessionId).put("pdbId", pdbId);
            sessionStore.getSession(sessionId).put("bindingSite", mapper.writeValueAsString(res.get("binding_site")));

            // 2. Construct the link (Use a config variable for the host in production)
            String downloadUrl = "http://localhost:8080/api/files/download?sessionId=" + sessionId + "&type=receptor";

            // 3. Return info + LINK (Notice we don't return the raw 'path' variable to the AI anymore)
            Map<String, Object> site = (Map<String, Object>) res.get("binding_site");
            return String.format(
                    "✅ Receptor %s prepared successfully.\n" +
                            "🔗 Download Link: %s\n" +
                            "📍 Binding site: center=(%.2f, %.2f, %.2f), box=(%.1f × %.1f × %.1f Å)\n" +
                            "🔍 Source: %s",
                    pdbId, downloadUrl,
                    ((Number) site.get("cx")).doubleValue(), ((Number) site.get("cy")).doubleValue(), ((Number) site.get("cz")).doubleValue(),
                    ((Number) site.get("sx")).doubleValue(), ((Number) site.get("sy")).doubleValue(), ((Number) site.get("sz")).doubleValue(),
                    site.get("source")
            );
        } catch (Exception e) {
            return "❌ Error parsing response: " + e.getMessage();
        }
    }
    @Tool(description = "Prepare ligand for docking from SMILES and generate a download link.")
    public String prepareLigand(@ToolParam(description = "SMILES string") String smiles) {
        String sessionId = SessionContext.getSessionId();
        String result = pythonService.run("prepare_ligand.py", "{ \"smiles\": \"" + smiles + "\" }");

        try {
            Map<String, Object> res = mapper.readValue(result, Map.class);
            if ("error".equals(res.get("status"))) return "❌ Failed: " + res.get("message");

            sessionStore.getSession(sessionId).put("ligandPath", (String) res.get("path"));

            String downloadUrl = "http://localhost:8080/api/files/download?sessionId=" + sessionId + "&type=ligand";

            return String.format("✅ Ligand prepared.\n🔗 Download Link: %s\n🧪 Method: %s",
                    downloadUrl, res.getOrDefault("method", "unknown"));
        } catch (Exception e) {
            return "❌ Error: " + e.getMessage();
        }
    }

    @Tool(description = "Run AutoDock Vina molecular docking using the previously prepared receptor and ligand.")
    public String runDocking() {

        String sessionId = SessionContext.getSessionId();
        Map<String, Object> session = sessionStore.getSession(sessionId);

        String receptor    = (String) session.get("receptorPath");
        String ligand      = (String) session.get("ligandPath");
        String pdbId       = (String) session.getOrDefault("pdbId", "");
        String bindingSiteJson = (String) session.get("bindingSite");

        if (receptor == null || ligand == null) {
            return "❌ Error: Please prepare receptor and ligand first using prepareReceptor() and prepareLigand().";
        }

        // Build input JSON — include binding site so docking.py uses correct grid
        String input;
        try {
            input = String.format(
                    "{ \"receptor\": \"%s\", \"ligand\": \"%s\", \"pdbId\": \"%s\", \"binding_site\": %s }",
                    receptor, ligand, pdbId,
                    bindingSiteJson != null ? bindingSiteJson : "null"
            );
        } catch (Exception e) {
            input = String.format(
                    "{ \"receptor\": \"%s\", \"ligand\": \"%s\", \"pdbId\": \"%s\" }",
                    receptor, ligand, pdbId
            );
        }

        String result = pythonService.run("docking.py", input);

        if (result.startsWith("PYTHON_ERROR")) {
            return "❌ Docking script error:\n" + result;
        }

        return result; // Return full JSON — AI will format it
    }

    @Tool(description = "Run complete molecular docking pipeline: prepare receptor from PDB ID, prepare ligand from SMILES, then dock. Use this for a single-step docking request.")
    public String fullDockingPipeline(
            @ToolParam(description = "Valid SMILES string of the ligand") String smiles,
            @ToolParam(description = "4-character PDB ID of the receptor") String pdbId) {

        String receptorResult = prepareReceptor(pdbId);
        if (receptorResult.startsWith("❌")) {
            return receptorResult;
        }

        String ligandResult = prepareLigand(smiles);
        if (ligandResult.startsWith("❌")) {
            return ligandResult;
        }

        return runDocking();
    }
}