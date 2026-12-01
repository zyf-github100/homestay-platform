const MAX_FILE_SIZE = 10 * 1024 * 1024
const AVATAR_SIZE = 384
const ALLOWED_TYPES = ['image/jpeg', 'image/png', 'image/webp']

export async function prepareProfileAvatar(file) {
  if (!ALLOWED_TYPES.includes(file.type)) throw new Error('请选择 JPG、PNG 或 WebP 图片。')
  if (file.size > MAX_FILE_SIZE) throw new Error('请选择 10 MB 以内的图片。')

  let image
  try {
    image = await createImageBitmap(file)
    const canvas = document.createElement('canvas')
    canvas.width = AVATAR_SIZE
    canvas.height = AVATAR_SIZE
    const context = canvas.getContext('2d')
    const side = Math.min(image.width, image.height)
    context.fillStyle = '#fff'
    context.fillRect(0, 0, AVATAR_SIZE, AVATAR_SIZE)
    context.drawImage(image, (image.width - side) / 2, (image.height - side) / 2, side, side, 0, 0, AVATAR_SIZE, AVATAR_SIZE)
    return canvas.toDataURL('image/jpeg', 0.86)
  } catch {
    throw new Error('这张图片无法读取，请重新选择。')
  } finally {
    image?.close()
  }
}
