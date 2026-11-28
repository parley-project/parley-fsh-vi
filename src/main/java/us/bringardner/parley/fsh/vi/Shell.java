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
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Runs a shell command for the filters and :! commands: its input is text, its result the text it wrote
 * (what it wrote as an error too). It runs on the machine fsh runs on, in the directory fsh was started in.
 * 
 * @author Tony Bringardner
 */
class Shell {

	/** what a command did */
	static class Result {
		final String output;
		final int status;

		Result(String output, int status) {
			this.output = output;
			this.status = status;
		}
	}

	static Result run(String command, String input, int seconds) throws IOException {
		boolean windows = System.getProperty("os.name", "").toLowerCase().startsWith("windows");
		ProcessBuilder pb = new ProcessBuilder(windows ? new String[] {"cmd", "/c", command} : new String[] {"/bin/sh", "-c", command});
		pb.redirectErrorStream(true);
		Process p = pb.start();
		try {
			byte[] in = input == null ? new byte[0] : input.getBytes(StandardCharsets.UTF_8);
			Thread feeder = new Thread(()->{
				try( OutputStream out = p.getOutputStream() ) {
					out.write(in);
				} catch( IOException e ) {
					// the command did not read all of it: that is its business
				}
			}, "vi-shell-input");
			feeder.setDaemon(true);
			feeder.start();
			byte[] out;
			try( InputStream is = p.getInputStream() ) {
				out = is.readAllBytes();
			}
			if( !p.waitFor(seconds, TimeUnit.SECONDS) ) {
				p.destroyForcibly();
				throw new IOException("the command did not end in "+seconds+" seconds");
			}
			return new Result(new String(out, StandardCharsets.UTF_8), p.exitValue());
		} catch( InterruptedException e ) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted", e);
		} finally {
			p.destroy();
		}
	}
}
