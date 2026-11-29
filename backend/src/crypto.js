import crypto from 'node:crypto';

function getEncryptionKey() {
  const secret = process.env.ENCRYPTION_SECRET || 'aetherchat-default-dev-encryption-key!';
  return crypto.createHash('sha256').update(secret).digest();
}

export function encryptApiKey(plainKey) {
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv('aes-256-gcm', getEncryptionKey(), iv);
  const encrypted = Buffer.concat([cipher.update(plainKey, 'utf8'), cipher.final()]);
  const tag = cipher.getAuthTag();
  return `${iv.toString('hex')}:${tag.toString('hex')}:${encrypted.toString('hex')}`;
}

export function decryptApiKey(payload) {
  const [ivHex, tagHex, dataHex] = payload.split(':');
  const decipher = crypto.createDecipheriv(
    'aes-256-gcm',
    getEncryptionKey(),
    Buffer.from(ivHex, 'hex')
  );
  decipher.setAuthTag(Buffer.from(tagHex, 'hex'));
  const decrypted = Buffer.concat([
    decipher.update(Buffer.from(dataHex, 'hex')),
    decipher.final(),
  ]);
  return decrypted.toString('utf8');
}

export function maskApiKey(plainKey) {
  if (!plainKey || plainKey.length <= 8) return '••••••••';
  return `${plainKey.slice(0, 4)}••••${plainKey.slice(-4)}`;
}
