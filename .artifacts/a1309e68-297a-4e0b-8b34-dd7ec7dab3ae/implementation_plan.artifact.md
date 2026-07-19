# Implementation Plan - Tabular LIN Monitor & Precision Framing

Redesign the Monitor tab to match a professional LIN analyzer table format and implement length-aware framing for accurate data capture.

## User Review Required

> [!IMPORTANT]
> The table layout will use a monospaced font to ensure perfect alignment of hexadecimal values, similar to the provided reference image.

## Proposed Changes

### [Protocol Engine] Precision Framing
#### [MODIFY] [LinProtocolEngine.kt](file:///O:/01_Dev/OpenLINdroid/app/src/main/java/com/example/openlindroid/LinProtocolEngine.kt)
- Add a mechanism to look up expected frame lengths based on PID.
- Finalize frames immediately upon receiving the expected number of bytes (Sync + PID + Data + CS).
- Ensure the "Header" always includes the Break (`00`) and Sync (`55`) bytes.

### [ViewModel] Data Integration
#### [MODIFY] [LinViewModel.kt](file:///O:/01_Dev/OpenLINdroid/app/src/main/java/com/example/openlindroid/LinViewModel.kt)
- Map `LinFrameChunk` to the new `LinMessage` fields required for the table.
- Pass LDF frame definitions to the engine for length-aware parsing.

### [UI] Tabular Monitor
#### [MODIFY] [MainActivity.kt](file:///O:/01_Dev/OpenLINdroid/app/src/main/java/com/example/openlindroid/MainActivity.kt)
- Create a header row for the monitor table.
- Implement `MonitorScreen` as a scrollable list of horizontal rows.
- Use a compact, data-dense design to maximize information visibility.

## Verification Plan

### Manual Verification
- Verify that ID `0x24` (PID `0x64`) shows exactly 2 data bytes as per the example.
- Verify that "NoAnswer" appears for frames where only the header is captured.
- Compare the final UI with the reference screenshot for visual consistency.
