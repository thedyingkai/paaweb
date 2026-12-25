export type PhotoSize = { url: string; width: number; height: number };

export type PhotoFields = {
  imageSizes?: PhotoSize[];
  medalSizes?: PhotoSize[];
};

// Keep literal file URLs in the CMS so the existing public-reference and
// deletion checks apply independently to every resolution.
export function uploadedPhoto(data: unknown) {
  const response = data as { fileId?: number; sizes?: { fileId: number; width: number; height: number }[] };
  const positive = (value: number) => Number.isSafeInteger(value) && value > 0;
  if (!Array.isArray(response?.sizes) || !response.sizes.length
    || response.sizes.some(s => !s || !positive(s.fileId) || !positive(s.width) || !positive(s.height))
    || response.sizes[response.sizes.length - 1].fileId !== response.fileId) return null;
  const sizes = response.sizes.map(({ fileId, width, height }) => ({
    url: `/api/file/image/${fileId}`, width, height,
  }));
  return { url: sizes[sizes.length - 1].url, sizes };
}

export function responsivePhoto(url: string, sizes: PhotoSize[] | undefined, displayWidth: string) {
  // A pasted URL or an older entry with no variants still works on its own.
  if (!Array.isArray(sizes) || sizes.length < 2 || sizes[sizes.length - 1]?.url !== url
    || sizes.some(s => !s || !/^\/api\/file\/image\/[1-9]\d*$/.test(s.url)
      || !Number.isSafeInteger(s.width) || s.width <= 0)) return { src: url };
  return {
    src: url,
    srcSet: sizes.map(size => `${size.url} ${size.width}w`).join(', '),
    sizes: displayWidth,
  };
}
