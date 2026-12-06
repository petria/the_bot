import { fireEvent, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { getUploadOptions, uploadMedia } from '../api/mediaUploads';
import { renderPage } from '../test/pageTestUtils';
import { MediaUploadPage } from './MediaUploadPage';

vi.mock('../api/mediaUploads');

const link = 'https://bot.test/m/aB3kLm82Qr';
const photo = new File(['image'], 'photo.png', { type: 'image/png' });

describe('MediaUploadPage', () => {
  beforeEach(() => {
    vi.resetAllMocks();
    vi.mocked(getUploadOptions).mockResolvedValue({
      enabled: true,
      maxBytes: 1024,
      channelsAvailable: true,
      channels: [{ alias: 'IRC-TEST', label: 'IRC · #test' }],
    });
    vi.mocked(uploadMedia).mockResolvedValue({ url: link, announcement: 'not_requested' });
  });

  it('lets the user review a pasted image before upload and copy the share link', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
    renderPage(<MediaUploadPage />);
    const dropZone = await screen.findByText('Paste an image or drop a file');

    fireEvent.paste(dropZone, { clipboardData: { files: [photo] } });
    expect(screen.getByText('photo.png')).toBeInTheDocument();
    expect(uploadMedia).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: 'Upload' }));
    expect(await screen.findByDisplayValue(link)).toBeInTheDocument();
    expect(uploadMedia).toHaveBeenCalledWith(photo, '', '');
    fireEvent.click(screen.getByRole('button', { name: 'Copy link' }));
    await waitFor(() => expect(writeText).toHaveBeenCalledWith(link));
  });

  it('uploads a dropped image with a caption and keeps the link when the announcement fails', async () => {
    vi.mocked(uploadMedia).mockResolvedValue({ url: link, announcement: 'failed' });
    renderPage(<MediaUploadPage />);
    const dropZone = await screen.findByText('Paste an image or drop a file');

    fireEvent.drop(dropZone, { dataTransfer: { files: [photo], types: ['Files'] } });
    fireEvent.change(screen.getByLabelText('Announce to channel'), { target: { value: 'IRC-TEST' } });
    fireEvent.change(screen.getByLabelText('Image caption'), { target: { value: 'A new photo' } });
    fireEvent.click(screen.getByRole('button', { name: 'Upload and announce' }));

    expect(await screen.findByDisplayValue(link)).toBeInTheDocument();
    expect(screen.getByText('The file was saved, but the channel announcement could not be confirmed.')).toBeInTheDocument();
    expect(uploadMedia).toHaveBeenCalledWith(photo, 'IRC-TEST', 'A new photo');
  });

  it('accepts a PDF from the file picker when channels are unavailable', async () => {
    vi.mocked(getUploadOptions).mockResolvedValue({
      enabled: true, maxBytes: 1024, channelsAvailable: false, channels: [],
    });
    renderPage(<MediaUploadPage />);
    const pdf = new File(['document'], 'shared.pdf', { type: 'application/pdf' });

    fireEvent.change(await screen.findByLabelText('Choose a file'), { target: { files: [pdf] } });
    expect(screen.getByText('shared.pdf')).toBeInTheDocument();
    expect(screen.getByLabelText('Announce to channel')).toBeDisabled();
    expect(screen.queryByLabelText('Image caption')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Upload' }));

    expect(await screen.findByDisplayValue(link)).toBeInTheDocument();
    expect(uploadMedia).toHaveBeenCalledWith(pdf, '', '');
  });
});
