package dev.gimbal.terminal;

import com.jediterm.core.util.TermSize;
import com.jediterm.terminal.ProcessTtyConnector;
import com.jediterm.terminal.TtyConnectorResizeStrategy;
import com.jediterm.terminal.TtyConnectorResizeStrategyProvider;
import com.pty4j.PtyProcess;
import com.pty4j.WinSize;

import java.nio.charset.StandardCharsets;

/** Verbindet JediTerm mit der Pseudokonsole. */
final class PtyConnector extends ProcessTtyConnector implements TtyConnectorResizeStrategyProvider {
    private final PtyProcess process;

    PtyConnector(PtyProcess process) {
        super(process, StandardCharsets.UTF_8);
        this.process = process;
    }

    @Override
    public String getName() {
        return "gimbal";
    }

    @Override
    public void resize(TermSize size) {
        if (process.isAlive()) process.setWinSize(new WinSize(size.getColumns(), size.getRows()));
    }

    /** ConPTY zeichnet nach einem Resize neu; mehrere schnelle Resizes muessen zusammengefasst werden. */
    @Override
    public TtyConnectorResizeStrategy getResizeStrategy() {
        return TtyConnectorResizeStrategy.POSTPONED;
    }
}
