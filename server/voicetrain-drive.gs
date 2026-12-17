// Receives dictation samples from this modified FUTO Keyboard and saves them to Google Drive.
// Setup: README.md, "Uploading to Google Drive".

const TOKEN = 'paste-a-long-random-string-here';
const FOLDER_NAME = 'voicetrain';

function doPost(e) {
  if (e.parameter.token !== TOKEN) return reply({ ok: false, error: 'wrong token' });

  const sample = JSON.parse(e.postData.contents);
  if (!/^[0-9-]+$/.test(sample.id)) return reply({ ok: false, error: 'bad id' });

  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    const folder = folderNamed(FOLDER_NAME);
    replaceFile(folder, sample.id + '.wav', Utilities.newBlob(Utilities.base64Decode(sample.wav), 'audio/wav'));
    replaceFile(folder, sample.id + '.json', Utilities.newBlob(sample.json, 'application/json'));
  } finally {
    lock.releaseLock();
  }
  return reply({ ok: true });
}

function doGet(e) {
  if (e.parameter.token !== TOKEN) return reply({ ok: false, error: 'wrong token' });
  let samples = 0;
  const files = folderNamed(FOLDER_NAME).getFiles();
  while (files.hasNext()) if (files.next().getName().endsWith('.json')) samples++;
  return reply({ ok: true, samples: samples });
}

function folderNamed(name) {
  const found = DriveApp.getRootFolder().getFoldersByName(name);
  return found.hasNext() ? found.next() : DriveApp.getRootFolder().createFolder(name);
}

// A sample is sent again after a crash between upload and marking it uploaded, so overwrite by name.
function replaceFile(folder, name, blob) {
  const old = folder.getFilesByName(name);
  while (old.hasNext()) old.next().setTrashed(true);
  folder.createFile(blob.setName(name));
}

function reply(body) {
  return ContentService.createTextOutput(JSON.stringify(body)).setMimeType(ContentService.MimeType.JSON);
}
