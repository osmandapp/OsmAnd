package net.osmand.binary;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.commons.logging.Log;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.WireFormat;

import net.osmand.IndexConstants;
import net.osmand.PlatformUtil;
import net.osmand.binary.NameIndexReader.NameIndexReaderMatcher;
import net.osmand.binary.NameIndexReader.PrefixNameValue;

/**
 * Adds OsmAndNameTileIndex (OBF.proto) for the name indexes of a finished OBF: the sections are written before
 * versionConfirm, the other sections keep their bytes and offsets. The file must not be open for reading by others.
 * <p>
 * Usage for existing maps: NameTileIndexWriter file.obf...
 */
public class NameTileIndexWriter {

	/** environment variable: "true" - the search uses the sections, and they are added to the maps that have none */
	public static final boolean ENABLED = true;

	// exists while the sections are being written: the length of the map before that and its last bytes before versionConfirm
	private static final String JOURNAL_EXT = ".tileindex";
	private static final int JOURNAL_TAIL = 64;

	private static final Log log = PlatformUtil.getLog(NameTileIndexWriter.class);

	public static void main(String[] args) throws IOException {
		for (String file : args) {
			append(new File(file));
		}
	}

	/** the map has names and no sections of this version; only the list of the sections of the file is read */
	public static boolean isNeeded(File file) throws IOException {
		if (getJournal(file).exists()) {
			return true;
		}
		try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
			return isNeeded(new BinaryMapIndexReader(raf, file, false));
		}
	}

	private static boolean isNeeded(BinaryMapIndexReader reader) throws IOException {
		CodedInputStream in = reader.codedIS;
		in.seek(0);
		boolean names = false;
		for (int t = in.readTag(); t != 0; t = in.readTag()) {
			int field = WireFormat.getTagFieldNumber(t);
			if (field == NameTileIndexReader.STRUCTURE_FIELD_NUMBER) {
				long length = reader.readInt();
				long end = in.getTotalBytesRead() + length;
				in.readTag(); // version is the first field
				if (in.readUInt32() == NameTileIndexReader.VERSION) {
					return false;
				}
				in.seek(end);
				continue;
			}
			names |= field == OsmandOdb.OsmAndStructure.ADDRESSINDEX_FIELD_NUMBER
					|| field == OsmandOdb.OsmAndStructure.POIINDEX_FIELD_NUMBER;
			reader.skipUnknownField(t);
		}
		return names;
	}

	/** @return false if the map needs no sections */
	public static boolean append(File file) throws IOException {
		long modified = file.lastModified();
		try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
			restore(file, raf);
			raf.seek(0);
			BinaryMapIndexReader reader = new BinaryMapIndexReader(raf, file);
			if (!isNeeded(reader)) {
				return false;
			}
			long time = System.currentTimeMillis();
			List<byte[]> sections = new ArrayList<>();
			for (int i = 0; i < reader.getAddressIndexes().size(); i++) {
				sections.add(build(reader, new NameIndexReader(reader.getAddressIndexes().get(i)), i));
			}
			for (int i = 0; i < reader.getPoiIndexes().size(); i++) {
				sections.add(build(reader, new NameIndexReader(reader.getPoiIndexes().get(i)), i));
			}
			long oldLength = raf.length();
			write(file, raf, sections);
			log.info(String.format("Name tile index of %s: %,d of %,d bytes, %,d ms", file.getName(),
					raf.length() - oldLength, raf.length(), System.currentTimeMillis() - time));
		}
		// the date of a map is compared with the date of its update
		file.setLastModified(modified);
		return true;
	}

	private static void write(File file, RandomAccessFile raf, List<byte[]> sections) throws IOException {
		byte[] confirm = getVersionConfirm();
		long length = raf.length();
		byte[] end = new byte[confirm.length];
		raf.seek(length - end.length);
		raf.readFully(end);
		if (!Arrays.equals(confirm, end)) {
			throw new IOException("No versionConfirm at the end of " + file);
		}
		try (RandomAccessFile journal = new RandomAccessFile(getJournal(file), "rw")) {
			journal.writeLong(length);
			journal.write(readTail(raf, length));
			journal.getFD().sync();
		}
		try {
			raf.seek(length - confirm.length);
			for (byte[] section : sections) {
				raf.write(NameTileIndexReader.STRUCTURE_FIELD_NUMBER << 3 | WireFormat.WIRETYPE_FIXED32_LENGTH_DELIMITED);
				raf.writeInt(section.length);
				raf.write(section);
			}
			raf.write(confirm);
			raf.getFD().sync();
		} catch (IOException e) {
			restore(file, raf); // no space left
			throw e;
		}
		deleteJournal(file);
	}

	/** the map as it was before the sections if their writing was interrupted */
	private static void restore(File file, RandomAccessFile raf) throws IOException {
		File journalFile = getJournal(file);
		if (!journalFile.exists()) {
			return;
		}
		long length = 0;
		byte[] tail = new byte[JOURNAL_TAIL];
		try (RandomAccessFile journal = new RandomAccessFile(journalFile, "r")) {
			// the map is not changed yet if the journal is not complete
			if (journal.length() == Long.BYTES + JOURNAL_TAIL) {
				length = journal.readLong();
				journal.readFully(tail);
			}
		}
		// the map could be downloaded again since then
		if (length > 0 && raf.length() >= length - getVersionConfirm().length && Arrays.equals(tail, readTail(raf, length))) {
			byte[] confirm = getVersionConfirm();
			raf.setLength(length);
			raf.seek(length - confirm.length);
			raf.write(confirm);
			raf.getFD().sync();
		}
		deleteJournal(file);
	}

	private static byte[] readTail(RandomAccessFile raf, long length) throws IOException {
		byte[] tail = new byte[JOURNAL_TAIL];
		raf.seek(length - getVersionConfirm().length - JOURNAL_TAIL);
		raf.readFully(tail);
		return tail;
	}

	private static File getJournal(File file) {
		return new File(file.getPath() + JOURNAL_EXT);
	}

	private static void deleteJournal(File file) throws IOException {
		if (!getJournal(file).delete()) {
			throw new IOException("Can't delete " + getJournal(file));
		}
	}

	/** the last field of the file */
	private static byte[] getVersionConfirm() throws IOException {
		byte[] confirm = new byte[CodedOutputStream.computeInt32Size(OsmandOdb.OsmAndStructure.VERSIONCONFIRM_FIELD_NUMBER,
				IndexConstants.BINARY_MAP_VERSION)];
		CodedOutputStream out = CodedOutputStream.newInstance(confirm);
		out.writeInt32(OsmandOdb.OsmAndStructure.VERSIONCONFIRM_FIELD_NUMBER, IndexConstants.BINARY_MAP_VERSION);
		out.flush();
		return confirm;
	}

	private static byte[] build(BinaryMapIndexReader reader, NameIndexReader names, int number) throws IOException {
		BinaryIndexPart index = names.poiRegion != null ? names.poiRegion : names.addressRegion;
		NameTileIndexBuilder builder = new NameTileIndexBuilder(index, number);
		List<PrefixNameValue> keys = reader.readFullNameIndex(names.setKeysOnly(true).setQuery("", new NameIndexReaderMatcher("") {
			@Override
			public boolean matchKey(String key) {
				return true;
			}
		}));
		if (keys != null) {
			for (PrefixNameValue key : keys) {
				builder.addBlock(key.shift, reader.readNameIndexBlock(names, key.shift));
			}
		}
		return builder.build();
	}
}
