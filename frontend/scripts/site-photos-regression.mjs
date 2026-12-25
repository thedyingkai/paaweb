// node --experimental-strip-types scripts/site-photos-regression.mjs
import assert from 'node:assert/strict';
import { responsivePhoto, uploadedPhoto } from '../src/lib/site-photos.ts';

const payload = {
  fileId: 3,
  sizes: [
    { fileId: 1, width: 960, height: 640 },
    { fileId: 2, width: 1920, height: 1280 },
    { fileId: 3, width: 3840, height: 2560 },
  ],
};
const photo = uploadedPhoto(payload);
assert.equal(photo.url, '/api/file/image/3');
const props = responsivePhoto(photo.url, photo.sizes, '100vw');
assert.equal(props.src, photo.url);
assert.equal(props.srcSet, '/api/file/image/1 960w, /api/file/image/2 1920w, /api/file/image/3 3840w');
assert.equal(props.sizes, '100vw');
assert.equal(responsivePhoto(photo.url, photo.sizes, '420px').sizes, '420px');
assert.deepEqual(responsivePhoto('/changed.jpg', photo.sizes, '100vw'), { src: '/changed.jpg' });
assert.deepEqual(responsivePhoto('/old.jpg', undefined, '100vw'), { src: '/old.jpg' });
assert.equal(uploadedPhoto(null), null);
assert.equal(uploadedPhoto({ fileId: 3, sizes: [] }), null);
assert.equal(uploadedPhoto({ ...payload, fileId: 4 }), null);
assert.equal(uploadedPhoto({ fileId: 1, sizes: [{ fileId: 1, width: 0, height: 0 }] }), null);
console.log('Site photo upload, responsive source selection and legacy fallbacks passed.');
