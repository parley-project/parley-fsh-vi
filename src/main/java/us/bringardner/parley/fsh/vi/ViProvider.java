/**
 * <PRE>
 *
 * Copyright Tony Bringardner 2026 <A href="http://bringardner.com/tony">Tony Bringardner</A>
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *       <A href="http://www.apache.org/licenses/LICENSE-2.0">http://www.apache.org/licenses/LICENSE-2.0</A>
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 *  </PRE>
 *
 *	@author Tony Bringardner
 */
package us.bringardner.parley.fsh.vi;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import us.bringardner.fsh.NativeKeyboard;
import us.bringardner.fsh.ShellCommand;
import us.bringardner.fsh.ShellContext;
import us.bringardner.fsh.spi.BrowserProvider;
import us.bringardner.fsh.spi.EditRequest;
import us.bringardner.fsh.spi.EditorProvider;
import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.viewer.tui.lanterna.Tui;
import us.bringardner.parley.fsh.scribe.Stored;
import us.bringardner.parley.fsh.scribe.SuspendGuard;

/**
 * vi, for fsh's edit (edit --with vi). It edits the file where it is, on whatever file system it is, and
 * saves it through Scribe's {@link Stored}. fsh lends it the terminal while it runs.
 */
public class ViProvider implements EditorProvider {

	@Override
	public String name() {
		return "vi";
	}

	@Override
	public String description() {
		return "vi: modes, operators and motions, registers, macros, ex commands; saves in place, with a check that the file has not changed";
	}

	@Override
	public boolean available(ShellContext ctx) {
		return BrowserProvider.onTerminal(ctx);
	}

	@Override
	public int edit(ShellContext ctx, EditRequest request) throws IOException {
		return run(ctx, List.of(request));
	}

	/** edit a b c: one session with an argument list, so :n goes to the next file, as in vi */
	@Override
	public int edit(ShellContext ctx, List<EditRequest> requests) throws IOException {
		return run(ctx, requests);
	}

	private int run(ShellContext ctx, List<EditRequest> requests) throws IOException {
		Stored stored = Stored.read(requests.get(0).file);
		Vi vi = new Vi(stored);
		List<String> names = new ArrayList<>();
		List<FileSource> files = new ArrayList<>();
		for(EditRequest r : requests) {
			names.add(r.name);
			files.add(r.file);
		}
		vi.setArgs(names, files);
		// (:n a b names files as the shell does: relative to its directory, a pattern for every match)
		vi.setResolver(name->ShellCommand.getFiles(ctx, name));
		try {
			vi.startup();
		} catch( IOException | RuntimeException e ) {
			vi.msg = "startup file: "+e.getMessage();
		}
		Object user = new Object();
		NativeKeyboard.lendTerminal(user);
		Runnable restoreSignals = SuspendGuard.install(()->{});
		try {
			Tui.run(screen->new ViView(screen, vi).run());
		} finally {
			restoreSignals.run();
			NativeKeyboard.reclaimTerminal(user);
		}
		if( vi.ended() && !vi.isClean() && vi.recovery() == null ) {
			// the terminal went away with changes in the text
			vi.keepCopy();
		}
		if( vi.recovery() != null ) {
			ctx.stderr.println("vi: your text is kept in "+vi.recovery());
		}
		return vi.status();
	}
}
