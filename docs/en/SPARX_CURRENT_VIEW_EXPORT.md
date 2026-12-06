# Export the displayed architecture to Sparx EA

Under **Architecture → Export**, choose **Sparx EA / XMI (copy, experimental)** to download the displayed working view as a ZIP. The export needs no further AI call. Use a separate EA test model for the import.

| File | What you can check |
|---|---|
| `architecture.xmi` | Elements and directed relationships in profile `sparx-xmi-2.1@3`. Stereotypes and tags identify the original Taxonomy type, including relationships carried as UML Associations. Recorded relationship evidence appears in tags and connector notes. |
| `manifest.json` | Source IDs, new delivery GUIDs, source and target endpoints, mappings, losses and the XMI SHA-256. |
| `README.txt` | Import instructions for the test copy. |

Read the manifest and check the types, directions and losses before import. Keep diagram import disabled in EA. The XMI carries the model objects and connectors. Native diagram placement is available through QEA file exchange. Each direct export has its own GUID namespace and leaves the working view and synchronization checkpoint intact.

For repeat deliveries with stable mappings, open **Tool integrations** in the architecture editor. You can review XMI changes there before applying them. With the optional Sparx plugin you can also deliver a `.qea` copy based on the exact file previously imported. The editor has a separate checkpoint assessment for ADMBw C1–S1/R7 delivery. Product acceptance of these copies in a licensed EA installation is outstanding. [Tool integrations](../features/sparx-integration.md) · [ADMBw delivery](ARCHITECTURE_EDITOR.md#prepare-an-admbw-delivery)
