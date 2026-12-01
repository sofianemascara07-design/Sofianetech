import type { Writable } from 'stream';

const CRC32_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let i = 0; i < 256; i++) {
    let c = i;
    for (let j = 0; j < 8; j++) {
      c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    table[i] = c >>> 0;
  }
  return table;
})();

function updateCrc32(crc: number, buf: Uint8Array): number {
  let c = crc ^ 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c = CRC32_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  }
  return (c ^ 0xffffffff) >>> 0;
}

function getDosDateTime(date = new Date()): { time: number; date: number } {
  const year = Math.max(1980, date.getFullYear());
  const month = date.getMonth() + 1;
  const day = date.getDate();
  const hours = date.getHours();
  const mins = date.getMinutes();
  const secs = Math.floor(date.getSeconds() / 2);
  return {
    time: ((hours & 0x1f) << 11) | ((mins & 0x3f) << 5) | (secs & 0x1f),
    date: (((year - 1980) & 0x7f) << 9) | ((month & 0x0f) << 5) | (day & 0x1f),
  };
}

interface CentralDirEntry {
  nameBuf: Buffer;
  crc32: number;
  size: number;
  offset: number;
  dosTime: number;
  dosDate: number;
}

export class StreamingZipWriter {
  private readonly out: Writable;
  private offset = 0;
  private readonly entries: CentralDirEntry[] = [];
  private currentFile: {
    nameBuf: Buffer;
    offset: number;
    crc32: number;
    size: number;
    dosTime: number;
    dosDate: number;
  } | null = null;

  constructor(out: Writable) {
    this.out = out;
  }

  private async writeBuf(buf: Buffer): Promise<void> {
    this.offset += buf.length;
    if (!this.out.write(buf)) {
      await new Promise<void>((resolve, reject) => {
        const onDrain = () => {
          cleanup();
          resolve();
        };
        const onError = (err: Error) => {
          cleanup();
          reject(err);
        };
        const cleanup = () => {
          this.out.off('drain', onDrain);
          this.out.off('error', onError);
        };
        this.out.once('drain', onDrain);
        this.out.once('error', onError);
      });
    }
  }

  public async beginFile(fileName: string): Promise<void> {
    if (this.currentFile) {
      await this.endFile();
    }
    const cleanName = fileName.replace(/^\/+/, '').replace(/\\/g, '/');
    const nameBuf = Buffer.from(cleanName, 'utf8');
    const { time, date } = getDosDateTime();
    const headerOffset = this.offset;

    const lfh = Buffer.alloc(30 + nameBuf.length);
    lfh.writeUInt32LE(0x04034b50, 0); // Local file header signature
    lfh.writeUInt16LE(20, 4); // Version needed (2.0)
    lfh.writeUInt16LE(0x0808, 6); // Flags: Bit 3 (Data descriptor) + Bit 11 (UTF-8)
    lfh.writeUInt16LE(0, 8); // Compression method: 0 (STORE - APKs are already ZIP compressed)
    lfh.writeUInt16LE(time, 10);
    lfh.writeUInt16LE(date, 12);
    lfh.writeUInt32LE(0, 14); // CRC-32 deferred to Data Descriptor
    lfh.writeUInt32LE(0, 18); // Compressed size deferred
    lfh.writeUInt32LE(0, 22); // Uncompressed size deferred
    lfh.writeUInt16LE(nameBuf.length, 26);
    lfh.writeUInt16LE(0, 28); // Extra field length
    nameBuf.copy(lfh, 30);

    await this.writeBuf(lfh);
    this.currentFile = {
      nameBuf,
      offset: headerOffset,
      crc32: 0,
      size: 0,
      dosTime: time,
      dosDate: date,
    };
  }

  public async writeChunk(chunk: Uint8Array): Promise<void> {
    if (!this.currentFile || chunk.length === 0) return;
    this.currentFile.crc32 = updateCrc32(this.currentFile.crc32, chunk);
    this.currentFile.size += chunk.length;
    await this.writeBuf(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk));
  }

  public async addBufferFile(fileName: string, data: Buffer): Promise<void> {
    await this.beginFile(fileName);
    await this.writeChunk(data);
    await this.endFile();
  }

  public async endFile(): Promise<void> {
    if (!this.currentFile) return;
    const f = this.currentFile;
    this.currentFile = null;

    const dd = Buffer.alloc(16);
    dd.writeUInt32LE(0x08074b50, 0); // Data descriptor signature
    dd.writeUInt32LE(f.crc32 >>> 0, 4);
    dd.writeUInt32LE(f.size >>> 0, 8);
    dd.writeUInt32LE(f.size >>> 0, 12);
    await this.writeBuf(dd);

    this.entries.push({
      nameBuf: f.nameBuf,
      crc32: f.crc32 >>> 0,
      size: f.size >>> 0,
      offset: f.offset >>> 0,
      dosTime: f.dosTime,
      dosDate: f.dosDate,
    });
  }

  public async finalize(): Promise<void> {
    if (this.currentFile) {
      await this.endFile();
    }
    const cdOffset = this.offset;
    for (const entry of this.entries) {
      const cdh = Buffer.alloc(46 + entry.nameBuf.length);
      cdh.writeUInt32LE(0x02014b50, 0); // Central directory file header
      cdh.writeUInt16LE(20, 4); // Version made by
      cdh.writeUInt16LE(20, 6); // Version needed
      cdh.writeUInt16LE(0x0808, 8); // Flags: Bit 3 + Bit 11 UTF-8
      cdh.writeUInt16LE(0, 10); // STORE
      cdh.writeUInt16LE(entry.dosTime, 12);
      cdh.writeUInt16LE(entry.dosDate, 14);
      cdh.writeUInt32LE(entry.crc32, 16);
      cdh.writeUInt32LE(entry.size, 20);
      cdh.writeUInt32LE(entry.size, 24);
      cdh.writeUInt16LE(entry.nameBuf.length, 28);
      cdh.writeUInt16LE(0, 30); // Extra length
      cdh.writeUInt16LE(0, 32); // Comment length
      cdh.writeUInt16LE(0, 34); // Disk start
      cdh.writeUInt16LE(0, 36); // Internal attrs
      cdh.writeUInt32LE(0, 38); // External attrs
      cdh.writeUInt32LE(entry.offset, 42);
      entry.nameBuf.copy(cdh, 46);
      await this.writeBuf(cdh);
    }

    const cdSize = this.offset - cdOffset;
    const eocd = Buffer.alloc(22);
    eocd.writeUInt32LE(0x06054b50, 0); // End of central directory
    eocd.writeUInt16LE(0, 4);
    eocd.writeUInt16LE(0, 6);
    eocd.writeUInt16LE(this.entries.length, 8);
    eocd.writeUInt16LE(this.entries.length, 10);
    eocd.writeUInt32LE(cdSize >>> 0, 12);
    eocd.writeUInt32LE(cdOffset >>> 0, 16);
    eocd.writeUInt16LE(0, 20);
    await this.writeBuf(eocd);
  }
}
